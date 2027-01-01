package com.him.dungeons.platform;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.util.ConfigUtil;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import net.querz.nbt.io.NBTInputStream;
import net.querz.nbt.io.NamedTag;
import net.querz.nbt.io.SNBTUtil;
import net.querz.nbt.tag.Tag;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.yaml.snakeyaml.Yaml;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * 开放平台服务：GitHub Release 解析、断点续传下载、SHA256 校验、
 * 安全解压、完整性检查、可读 NBT 提取与脚本人工核查流程。
 */
public final class PlatformService {

    public static final String UA = "HimDungeons-OpenPlatform/6.2";

    private static final Set<String> ALLOWED_EXT = Set.of(
            "yml", "yaml", "schem", "json", "himdsl", "txt", "md", "nbt");

    private final HimDungeons plugin;
    private final PlatformStore store;
    private final HttpClient http;
    private final Set<String> activeDownloads = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PickState> pickStates = new ConcurrentHashMap<>();
    private final Map<UUID, List<RepoEntry>> searchStates = new ConcurrentHashMap<>();
    private final Map<String, List<NbtEntry>> nbtCache = new ConcurrentHashMap<>();

    public PlatformService(HimDungeons plugin) {
        this.plugin = plugin;
        this.store = PlatformStore.get();
        HttpClient.Builder hb = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL);
        SSLContext ssl = buildSslContext();
        if (ssl != null) hb.sslContext(ssl);
        this.http = hb.build();
    }

    /**
     * 构建 HTTPS 上下文：在默认信任库（JDK cacerts）之外，额外信任操作系统根证书库
     * （Windows-ROOT）。部分服务器装有带 HTTPS 拦截的杀软/代理，其 CA 只安装在系统
     * 根证书里而不在 JDK cacerts 中，会导致 Java HttpClient 报 PKIX path building failed。
     */
    private static SSLContext buildSslContext() {
        try {
            List<X509TrustManager> managers = new ArrayList<>();
            TrustManagerFactory def = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            def.init((KeyStore) null);
            for (TrustManager tm : def.getTrustManagers()) {
                if (tm instanceof X509TrustManager x) managers.add(x);
            }
            try {
                KeyStore osStore = loadOsRootStore();
                if (osStore != null) {
                    TrustManagerFactory osf = TrustManagerFactory.getInstance(
                            TrustManagerFactory.getDefaultAlgorithm());
                    osf.init(osStore);
                    for (TrustManager tm : osf.getTrustManagers()) {
                        if (tm instanceof X509TrustManager x) managers.add(x);
                    }
                }
            } catch (Throwable ignored) {}
            if (managers.isEmpty()) return null;
            X509TrustManager composite = new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType)
                        throws java.security.cert.CertificateException {
                    java.security.cert.CertificateException last = null;
                    for (X509TrustManager tm : managers) {
                        try {
                            tm.checkClientTrusted(chain, authType);
                            return;
                        } catch (java.security.cert.CertificateException e) {
                            last = e;
                        }
                    }
                    throw last == null
                            ? new java.security.cert.CertificateException("untrusted")
                            : last;
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType)
                        throws java.security.cert.CertificateException {
                    java.security.cert.CertificateException last = null;
                    for (X509TrustManager tm : managers) {
                        try {
                            tm.checkServerTrusted(chain, authType);
                            return;
                        } catch (java.security.cert.CertificateException e) {
                            last = e;
                        }
                    }
                    throw last == null
                            ? new java.security.cert.CertificateException("untrusted")
                            : last;
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    List<X509Certificate> all = new ArrayList<>();
                    for (X509TrustManager tm : managers) {
                        Collections.addAll(all, tm.getAcceptedIssuers());
                    }
                    return all.toArray(new X509Certificate[0]);
                }
            };
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{composite}, null);
            return ctx;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 读取操作系统根证书库；Windows 使用 Windows-ROOT，其它系统返回 null。 */
    private static KeyStore loadOsRootStore() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) return null;
        KeyStore ks = KeyStore.getInstance("Windows-ROOT");
        ks.load(null, null);
        return ks;
    }

    // ==================== 数据类 ====================

    public static final class PackEntry {
        public final String name;
        public final String file;
        public final String sha256;
        public final String version;
        public final String description;

        public PackEntry(String name, String file, String sha256, String version, String description) {
            this.name = name;
            this.file = file;
            this.sha256 = normalizeSha(sha256);
            this.version = version == null ? "" : version;
            this.description = description == null ? "" : description;
        }

        /** 实际发布资产文件名（.zip） */
        public String assetName() {
            if (file != null && !file.isBlank()) return file;
            if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".zip")) return name;
            return (name == null ? "pack" : name) + ".zip";
        }

        public String displayName() {
            if (name != null && !name.isBlank()) {
                return name.toLowerCase(Locale.ROOT).endsWith(".zip")
                        ? name.substring(0, name.length() - 4) : name;
            }
            String a = assetName();
            return a.toLowerCase(Locale.ROOT).endsWith(".zip")
                    ? a.substring(0, a.length() - 4) : a;
        }
    }

    public static final class RepoEntry {
        public final String owner;
        public final String name;
        public final String fullName;
        public final String description;
        public final String htmlUrl;
        public final long stars;

        public RepoEntry(String owner, String name, String fullName,
                         String description, String htmlUrl, long stars) {
            this.owner = owner == null ? "" : owner;
            this.name = name == null ? "" : name;
            this.fullName = fullName == null ? "" : fullName;
            this.description = description == null ? "" : description;
            this.htmlUrl = htmlUrl == null ? "" : htmlUrl;
            this.stars = stars;
        }
    }

    public static final class PickState {
        public final String author;
        public final String repo;
        public final String tag;
        public final List<PackEntry> entries;

        public PickState(String author, String repo, String tag, List<PackEntry> entries) {
            this.author = author;
            this.repo = repo;
            this.tag = tag;
            this.entries = entries;
        }
    }

    public static final class NbtEntry {
        public final String file;
        public final int x, y, z;
        public final String snbt;

        public NbtEntry(String file, int x, int y, int z, String snbt) {
            this.file = file;
            this.x = x;
            this.y = y;
            this.z = z;
            this.snbt = snbt;
        }
    }

    private static final class ReleaseData {
        final String tag;          // 解析到的 tag（可能为 null 表示 latest）
        final List<PackEntry> entries;
        final Map<String, String> assetUrls;

        ReleaseData(String tag, List<PackEntry> entries, Map<String, String> assetUrls) {
            this.tag = tag;
            this.entries = entries;
            this.assetUrls = assetUrls;
        }
    }

    private static final class ScanOutcome {
        boolean ok;
        String errorKey;
        String dungeonName;
        String zipName;
        List<String> unexpectedExt = new ArrayList<>();
        List<NbtEntry> nbtEntries = new ArrayList<>();
        List<String> scriptPaths = new ArrayList<>();
        String snbtRaw = "";
    }

    /** 多线程下载进度：按线程分段记录已下载字节，供 ActionBar 进度条显示。 */
    private static final class DownloadProgress {
        final UUID playerId;
        final String fileName;
        volatile long[] segTotal;
        volatile AtomicLongArray segDone;
        volatile boolean active = true;

        DownloadProgress(UUID playerId, String fileName, long[] segTotal) {
            this.playerId = playerId;
            this.fileName = fileName;
            this.segTotal = segTotal;
            this.segDone = new AtomicLongArray(segTotal.length);
        }

        void resetForSingle(long total) {
            this.segTotal = new long[]{Math.max(0, total)};
            this.segDone = new AtomicLongArray(1);
        }

        void reinit(long[] totals) {
            this.segTotal = totals;
            this.segDone = new AtomicLongArray(totals.length);
        }

        void setDone(int i, long v) {
            AtomicLongArray arr = segDone;
            if (i >= 0 && i < arr.length()) arr.set(i, v);
        }

        long total() {
            long s = 0;
            for (long t : segTotal) s += Math.max(0, t);
            return s;
        }
    }

    // ==================== 基础工具 ====================

    public static String keyForZip(String zipName) {
        return zipName.replace('.', '~');
    }

    public static String normalizeSha(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("sha256:")) s = s.substring("sha256:".length()).trim();
        return s;
    }

    public static String sha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRecursively(c);
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    private static void ensureDir(File dir) {
        if (!dir.exists()) dir.mkdirs();
    }

    public PickState getPickState(Player p) {
        return p == null ? null : pickStates.get(p.getUniqueId());
    }

    public void clearPickState(Player p) {
        if (p != null) pickStates.remove(p.getUniqueId());
    }

    public List<RepoEntry> getSearchResults(Player p) {
        return p == null ? null : searchStates.get(p.getUniqueId());
    }

    public void clearSearchResults(Player p) {
        if (p != null) searchStates.remove(p.getUniqueId());
    }

    /** 通过 GitHub API 搜索以 himdungeons- 开头的仓库，按 Star 降序；完成后主线程回调。 */
    public void searchCommunity(Player p, Consumer<Boolean> done) {
        if (p == null) return;
        final UUID uid = p.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean ok = false;
            try {
                String q = URLEncoder.encode("himdungeons- in:name", StandardCharsets.UTF_8);
                String url = "https://api.github.com/search/repositories?q=" + q
                        + "&sort=stars&order=desc&per_page=100";
                String text = httpGetString(url, "application/vnd.github+json");
                if (text != null) {
                    Map<String, Object> root = PlatformJson.asObject(PlatformJson.parse(text));
                    List<Object> items = root == null ? null : PlatformJson.asArray(root.get("items"));
                    if (items != null) {
                        List<RepoEntry> list = new ArrayList<>();
                        for (Object o : items) {
                            Map<String, Object> m = PlatformJson.asObject(o);
                            if (m == null) continue;
                            String name = PlatformJson.str(m, "name");
                            if (name == null
                                    || !name.toLowerCase(Locale.ROOT).startsWith("himdungeons-")) {
                                continue;
                            }
                            Map<String, Object> om = PlatformJson.asObject(m.get("owner"));
                            String owner = om == null ? "" : PlatformJson.str(om, "login");
                            if (owner == null) owner = "";
                            String full = PlatformJson.str(m, "full_name");
                            if (full == null || full.isBlank()) full = owner + "/" + name;
                            String desc = PlatformJson.str(m, "description");
                            String html = PlatformJson.str(m, "html_url");
                            long stars = PlatformJson.num(m, "stargazers_count", 0);
                            list.add(new RepoEntry(owner, name, full, desc, html, stars));
                        }
                        list.sort(Comparator.comparingLong((RepoEntry r) -> r.stars).reversed()
                                .thenComparing(r -> r.fullName, String.CASE_INSENSITIVE_ORDER));
                        searchStates.put(uid, list);
                        ok = true;
                    }
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("[Platform] community search failed: " + t);
            }
            final boolean fok = ok;
            sync(() -> {
                if (p.isOnline()) done.accept(fok);
            });
        });
    }

    // ==================== 用户输入 ====================

    /** 解析 {@code author/repo(/tag)/<DungeonPack>.zip} 并开始解析/下载（主线程调用）。 */
    public void handleInput(Player p, String raw) {
        if (p == null) return;
        String input = raw == null ? "" : raw.trim();
        if (input.isEmpty()) {
            MessageUtil.sendError(p, "platform.msg.invalid-input");
            return;
        }
        String[] parts = input.split("/");
        if (parts.length < 2 || parts.length > 4) {
            MessageUtil.sendError(p, "platform.msg.invalid-input");
            return;
        }
        String author = parts[0].trim();
        String repo = parts[1].trim();
        if (!author.matches("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
                || !repo.matches("[A-Za-z0-9_.-]+")) {
            MessageUtil.sendError(p, "platform.msg.invalid-input");
            return;
        }
        if (!repo.toLowerCase(Locale.ROOT).startsWith("himdungeons-")) {
            MessageUtil.sendError(p, "platform.msg.repo-prefix", "repo", repo);
            return;
        }
        String tag = null;
        String asset = null;
        if (parts.length == 3) {
            String seg = parts[2].trim();
            if (seg.toLowerCase(Locale.ROOT).endsWith(".zip")) asset = seg;
            else tag = seg;
        } else if (parts.length == 4) {
            tag = parts[2].trim();
            asset = parts[3].trim();
        }
        if (tag != null) {
            if (tag.isEmpty() || !tag.matches("[A-Za-z0-9_.+-]+")) {
                MessageUtil.sendError(p, "platform.msg.invalid-input");
                return;
            }
            if (tag.equalsIgnoreCase("latest")) tag = null;
        }
        if (asset != null) {
            if (!asset.toLowerCase(Locale.ROOT).endsWith(".zip")
                    || asset.contains("..") || asset.contains("\\")
                    || asset.contains("/")) {
                MessageUtil.sendError(p, "platform.msg.invalid-input");
                return;
            }
        }
        final String fTag = tag;
        final String fAsset = asset;
        MessageUtil.sendMessage(p, "platform.msg.resolving", "repo", author + "/" + repo);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                ReleaseData data = fetchRelease(author, repo, fTag);
                if (data == null) {
                    sync(() -> MessageUtil.sendError(p, "platform.msg.release-fetch-fail",
                            "repo", repo));
                    return;
                }
                if (fAsset == null) {
                    List<PackEntry> entries = data.entries;
                    if (entries.isEmpty()) {
                        sync(() -> MessageUtil.sendError(p, "platform.msg.pack-list-empty"));
                        return;
                    }
                    if (entries.size() == 1) {
                        PackEntry e = entries.get(0);
                        startDownload(p, author, repo, data.tag, e);
                    } else {
                        sync(() -> {
                            pickStates.put(p.getUniqueId(),
                                    new PickState(author, repo, data.tag, entries));
                            plugin.getEditorGuiManager().openPlatformPick(p);
                        });
                    }
                } else {
                    PackEntry match = findEntry(data.entries, fAsset);
                    if (match == null) {
                        sync(() -> MessageUtil.sendError(p, "platform.msg.entry-missing",
                                "file", fAsset));
                        return;
                    }
                    startDownload(p, author, repo, data.tag, match);
                }
            } catch (Throwable t) {
                sync(() -> MessageUtil.sendError(p, "platform.msg.release-fetch-fail",
                        "repo", repo));
            }
        });
    }

    public void downloadFromPick(Player p, int index) {
        PickState st = getPickState(p);
        if (st == null || index < 0 || index >= st.entries.size()) return;
        PackEntry e = st.entries.get(index);
        clearPickState(p);
        startDownload(p, st.author, st.repo, st.tag, e);
    }

    private static PackEntry findEntry(List<PackEntry> entries, String asset) {
        for (PackEntry e : entries) {
            if (e.assetName().equalsIgnoreCase(asset)) return e;
        }
        for (PackEntry e : entries) {
            if (e.displayName().equalsIgnoreCase(asset)) return e;
        }
        return null;
    }

    private void sync(Runnable r) {
        Bukkit.getScheduler().runTask(plugin, r);
    }

    // ==================== GitHub 解析 ====================

    private String releaseUrl(String author, String repo, String tag) {
        return tag == null
                ? "https://api.github.com/repos/" + author + "/" + repo + "/releases/latest"
                : "https://api.github.com/repos/" + author + "/" + repo + "/releases/tags/" + tag;
    }

    private String directAssetUrl(String author, String repo, String tag, String asset) {
        return tag == null
                ? "https://github.com/" + author + "/" + repo + "/releases/latest/download/" + asset
                : "https://github.com/" + author + "/" + repo + "/releases/download/" + tag + "/" + asset;
    }

    private String httpGetString(String url, String accept) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", UA)
                    .header("Accept", accept == null ? "*/*" : accept)
                    .GET().build();
            HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = resp.body()) {
                if (resp.statusCode() / 100 != 2) {
                    plugin.getLogger().warning("[Platform] GET " + url + " -> HTTP " + resp.statusCode());
                    return null;
                }
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[Platform] GET " + url + " failed: " + t);
            return null;
        }
    }

    private Map<String, Object> apiReleaseJson(String author, String repo, String tag) {
        String text = httpGetString(releaseUrl(author, repo, tag),
                "application/vnd.github+json");
        if (text == null) return null;
        return PlatformJson.asObject(PlatformJson.parse(text));
    }

    /** 先用 GitHub 直链取 pack.yml，失败再走 API；返回解析后的发布信息（失败 null）。 */
    private ReleaseData fetchRelease(String author, String repo, String tag) {
        String resolvedTag = tag;
        Map<String, String> assetUrls = new LinkedHashMap<>();
        String packText = null;

        // 1) 直链 releases/(latest|download/tag)/pack.yml
        String directPack = directAssetUrl(author, repo, tag, "pack.yml");
        packText = httpGetString(directPack, "*/*");
        if (packText == null) {
            // 2) API 回退
            Map<String, Object> rel = apiReleaseJson(author, repo, tag);
            if (rel != null) {
                String tagName = PlatformJson.str(rel, "tag_name");
                if (tagName != null && !tagName.isBlank()) resolvedTag = tagName;
                List<Object> assets = PlatformJson.asArray(rel.get("assets"));
                if (assets != null) {
                    for (Object o : assets) {
                        Map<String, Object> a = PlatformJson.asObject(o);
                        if (a == null) continue;
                        String name = PlatformJson.str(a, "name");
                        String url = PlatformJson.str(a, "browser_download_url");
                        if (url == null) url = PlatformJson.str(a, "url");
                        if (name == null || url == null) continue;
                        assetUrls.put(name, url);
                        if (name.equalsIgnoreCase("pack.yml")) {
                            packText = httpGetString(url, "*/*");
                        }
                    }
                }
            }
        }
        if (packText == null) return null;
        List<PackEntry> entries = parsePackYml(packText);
        if (entries == null) entries = new ArrayList<>();
        return new ReleaseData(resolvedTag, entries, assetUrls);
    }

    @SuppressWarnings("unchecked")
    private static List<PackEntry> parsePackYml(String text) {
        try {
            Object root = new Yaml().load(new StringReader(text));
            List<Object> list = null;
            if (root instanceof List<?> l) {
                list = new ArrayList<>((List<Object>) l);
            } else if (root instanceof Map<?, ?> m) {
                Object packs = null;
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (String.valueOf(e.getKey()).equalsIgnoreCase("packs")) {
                        packs = e.getValue();
                        break;
                    }
                }
                if (packs instanceof List<?> l) list = new ArrayList<>((List<Object>) l);
            }
            List<PackEntry> out = new ArrayList<>();
            if (list == null) return out;
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> raw)) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : raw.entrySet()) {
                    if (e.getKey() == null) continue;
                    String k = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT)
                            .replace("-", "").replace("_", "");
                    m.put(k, e.getValue());
                }
                String name = firstStr(m, "name", "pack", "displayname", "title");
                String file = firstStr(m, "file", "filename", "zip", "asset", "path");
                String sha = firstStr(m, "sha256", "sha", "hash", "checksum");
                String version = firstStr(m, "version", "ver");
                String desc = firstStr(m, "description", "desc", "about", "intro");
                if (name == null && file == null) continue;
                if (file == null && name != null && name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    file = name;
                }
                if (name == null && file != null) {
                    name = file.toLowerCase(Locale.ROOT).endsWith(".zip")
                            ? file.substring(0, file.length() - 4) : file;
                }
                out.add(new PackEntry(name, file, sha, version, desc));
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String firstStr(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            Object v = m.get(k);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v).trim();
        }
        return null;
    }

    // ==================== 下载（直链 + API 回退 + 断点续传） ====================

    private void startDownload(Player p, String author, String repo, String tag, PackEntry entry) {
        String asset = entry.assetName();
        String zipName = asset.replaceAll("[^A-Za-z0-9_.-]", "_");
        if (!zipName.toLowerCase(Locale.ROOT).endsWith(".zip")) zipName += ".zip";
        final String fZipName = zipName;
        String activeKey = p.getUniqueId() + "/" + fZipName;
        if (!activeDownloads.add(activeKey)) {
            MessageUtil.sendError(p, "platform.msg.busy", "file", fZipName);
            return;
        }
        final String expected = entry.sha256;
        if (expected == null || !expected.matches("[0-9a-f]{64}")) {
            activeDownloads.remove(activeKey);
            MessageUtil.sendError(p, "platform.msg.sha-missing", "file", asset);
            return;
        }
        MessageUtil.sendMessage(p, "platform.msg.downloading", "file", asset);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                File zip = store.zipFile(fZipName);
                String direct = directAssetUrl(author, repo, tag, asset);
                String finalUrl = resolveFinalUrl(direct);
                long total = probeSize(finalUrl);
                DownloadProgress prog = null;
                boolean ok;
                if (total > 0) {
                    int threads = chooseThreadCount(getDownloadThreads(), total);
                    prog = new DownloadProgress(p.getUniqueId(), asset,
                            splitSegments(total, threads));
                    final DownloadProgress fprog = prog;
                    sync(() -> startProgressTask(p, fprog));
                    ok = runDownloadAttempt(finalUrl, zip, prog);
                } else {
                    ok = downloadWithResume(finalUrl, zip, null);
                }
                if (!ok) {
                    // API 回退：解析浏览器下载地址后继续断点续传
                    String apiUrl = apiAssetUrl(author, repo, tag, asset);
                    if (apiUrl != null) {
                        String apiFinal = resolveFinalUrl(apiUrl);
                        if (prog != null) {
                            deleteDownloadParts(zip);
                            long apiTotal = probeSize(apiFinal);
                            if (apiTotal > 0) {
                                int threads = chooseThreadCount(getDownloadThreads(), apiTotal);
                                prog.reinit(splitSegments(apiTotal, threads));
                                ok = runDownloadAttempt(apiFinal, zip, prog);
                            } else {
                                prog.resetForSingle(0);
                                ok = downloadWithResume(apiFinal, zip, prog);
                            }
                        } else {
                            ok = downloadWithResume(apiFinal, zip, null);
                        }
                    }
                }
                if (prog != null) prog.active = false;
                if (!ok) {
                    sync(() -> MessageUtil.sendError(p, "platform.msg.download-fail",
                            "file", asset));
                    return;
                }
                String actualSha;
                try {
                    actualSha = sha256(zip);
                } catch (Exception e) {
                    sync(() -> MessageUtil.sendError(p, "platform.msg.download-fail",
                            "file", asset));
                    return;
                }
                if (!actualSha.equalsIgnoreCase(expected)) {
                    deleteRecursively(zip);
                    deleteDownloadParts(zip);
                    sync(() -> MessageUtil.sendError(p, "platform.msg.sha-mismatch",
                            "file", asset, "expected", expected, "actual", actualSha));
                    return;
                }

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("zipName", fZipName);
                meta.put("asset", asset);
                meta.put("author", author);
                meta.put("repo", repo);
                meta.put("tag", tag == null ? "latest" : tag);
                meta.put("packName", entry.displayName());
                meta.put("version", entry.version);
                meta.put("description", entry.description);
                meta.put("expectedSha256", expected);
                meta.put("actualSha256", actualSha);
                meta.put("downloadedAt", System.currentTimeMillis());
                meta.put("installed", false);
                meta.put("installedDungeon", "");

                String zipKey = keyForZip(fZipName);
                sync(() -> {
                    store.setPendingDownload(zipKey, meta);
                    MessageUtil.sendMessage(p, "platform.msg.description",
                            "name", entry.displayName(),
                            "version", entry.version,
                            "desc", entry.description.isEmpty() ? "-" : entry.description);
                    MessageUtil.sendMessage(p, "platform.msg.sha-ok", "sha", actualSha);
                });
                runExtractAndScan(p, zip, fZipName, meta);
            } catch (Throwable t) {
                plugin.getLogger().warning("[OpenPlatform] 下载异常: " + t);
                sync(() -> MessageUtil.sendError(p, "platform.msg.download-fail", "file", asset));
            } finally {
                activeDownloads.remove(activeKey);
            }
        });
    }

    private String apiAssetUrl(String author, String repo, String tag, String assetName) {
        Map<String, Object> rel = apiReleaseJson(author, repo, tag);
        if (rel == null) return null;
        List<Object> assets = PlatformJson.asArray(rel.get("assets"));
        if (assets == null) return null;
        for (Object o : assets) {
            Map<String, Object> a = PlatformJson.asObject(o);
            if (a == null) continue;
            String name = PlatformJson.str(a, "name");
            if (name != null && name.equalsIgnoreCase(assetName)) {
                String url = PlatformJson.str(a, "browser_download_url");
                if (url == null) url = PlatformJson.str(a, "url");
                return url;
            }
        }
        return null;
    }

    /** 配置中的下载线程数（config.yml: platform.download-threads，默认 8）。 */
    public int getDownloadThreads() {
        try {
            int n = ConfigUtil.getGlobalConfig().getInt("platform.download-threads", 8);
            if (n < 1) n = 1;
            if (n > 32) n = 32;
            return n;
        } catch (Throwable t) {
            return 8;
        }
    }

    /** 解析重定向后的最终直链地址（失败返回原地址）。 */
    private String resolveFinalUrl(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> resp = http.send(req, HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() / 100 == 2) return resp.uri().toString();
        } catch (Throwable ignored) {}
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=0-0")
                    .GET().build();
            HttpResponse<InputStream> resp = http.send(req,
                    HttpResponse.BodyHandlers.ofInputStream());
            int code = resp.statusCode();
            try (InputStream in = resp.body()) {
                if (code == 206) in.read();
            }
            if (code == 206 || code / 100 == 2) return resp.uri().toString();
        } catch (Throwable ignored) {}
        return url;
    }

    /** 探测文件总大小（HEAD，失败回退 Range 0-0）；未知返回 -1。 */
    private long probeSize(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> resp = http.send(req, HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() / 100 == 2) {
                long cl = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (cl > 0) return cl;
            }
        } catch (Throwable ignored) {}
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=0-0")
                    .GET().build();
            HttpResponse<InputStream> resp = http.send(req,
                    HttpResponse.BodyHandlers.ofInputStream());
            int code = resp.statusCode();
            long total = -1;
            if (code == 206) {
                String cr = resp.headers().firstValue("Content-Range").orElse(null);
                if (cr != null) {
                    int slash = cr.lastIndexOf('/');
                    if (slash >= 0) {
                        String t = cr.substring(slash + 1).trim();
                        if (!t.equals("*")) {
                            try { total = Long.parseLong(t); } catch (Exception ignored) {}
                        }
                    }
                }
            }
            try (InputStream in = resp.body()) {
                if (code == 206) in.read();
            }
            if (total > 0) return total;
            if (code / 100 == 2) {
                long cl = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (cl > 0) return cl;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private static int chooseThreadCount(int configured, long total) {
        int n = Math.max(1, Math.min(32, configured));
        if (total > 0) {
            long maxBySize = Math.max(1L, total / (128L * 1024L));
            if (n > maxBySize) n = (int) maxBySize;
        }
        return Math.max(1, n);
    }

    private static long[] splitSegments(long total, int n) {
        long[] out = new long[n];
        long base = total / n;
        long rem = total % n;
        for (int i = 0; i < n; i++) out[i] = base + (i < rem ? 1 : 0);
        return out;
    }

    private static File segmentFile(File dest, int idx) {
        return new File(dest.getParentFile(), dest.getName() + ".part." + idx);
    }

    private static void deleteSegmentParts(File dest, int n) {
        for (int i = 0; i < n; i++) deleteRecursively(segmentFile(dest, i));
    }

    private static void deleteDownloadParts(File dest) {
        deleteRecursively(new File(dest.getParentFile(), dest.getName() + ".part"));
        File dir = dest.getParentFile();
        if (dir != null && dir.isDirectory()) {
            File[] files = dir.listFiles((d, name) -> name.startsWith(dest.getName() + ".part."));
            if (files != null) for (File f : files) deleteRecursively(f);
        }
    }

    private boolean runDownloadAttempt(String url, File dest, DownloadProgress prog) {
        int n = prog.segTotal.length;
        if (n <= 1) return downloadWithResume(url, dest, prog);
        if (downloadMulti(url, dest, prog)) return true;
        deleteSegmentParts(dest, n);
        prog.resetForSingle(prog.total());
        return downloadWithResume(url, dest, prog);
    }

    /** 多线程分段 Range 下载：每段写入 .part.i，可断点续传；全部完成后合并为 dest。 */
    private boolean downloadMulti(String url, File dest, DownloadProgress prog) {
        ensureDir(dest.getParentFile());
        long[] totals = prog.segTotal;
        int n = totals.length;
        long[] starts = new long[n];
        long pos = 0;
        for (int i = 0; i < n; i++) {
            starts[i] = pos;
            pos += totals[i];
        }
        ExecutorService pool = Executors.newFixedThreadPool(n, r -> {
            Thread t = new Thread(r, "HimDungeons-Download");
            t.setDaemon(true);
            return t;
        });
        AtomicBoolean anyFailed = new AtomicBoolean(false);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> downloadSegment(
                        url, dest, idx, starts[idx], totals[idx], prog, anyFailed)));
            }
            boolean all = true;
            for (Future<Boolean> f : futures) {
                try {
                    if (!Boolean.TRUE.equals(f.get())) all = false;
                } catch (Exception e) {
                    all = false;
                }
            }
            if (!all) return false;
        } finally {
            pool.shutdownNow();
        }
        File merged = new File(dest.getParentFile(), dest.getName() + ".part");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(merged, false))) {
            for (int i = 0; i < n; i++) {
                File part = segmentFile(dest, i);
                if (!part.exists() || part.length() != totals[i]) return false;
                try (InputStream in = Files.newInputStream(part.toPath())) {
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
            }
        } catch (Exception e) {
            return false;
        }
        if (merged.length() != pos) return false;
        deleteSegmentParts(dest, n);
        try {
            Files.move(merged.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            return false;
        }
        return true;
    }

    private boolean downloadSegment(String url, File dest, int idx, long start, long length,
                                    DownloadProgress prog, AtomicBoolean anyFailed) {
        if (length <= 0) {
            prog.setDone(idx, 0);
            return true;
        }
        File part = segmentFile(dest, idx);
        ensureDir(dest.getParentFile());
        for (int attempt = 1; attempt <= 4; attempt++) {
            if (anyFailed.get()) return false;
            try {
                long existing = part.exists() ? part.length() : 0;
                if (existing > length) {
                    deleteRecursively(part);
                    existing = 0;
                }
                if (existing == length) {
                    prog.setDone(idx, length);
                    return true;
                }
                long from = start + existing;
                long to = start + length - 1;
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofMinutes(2))
                        .header("User-Agent", UA)
                        .header("Accept", "*/*")
                        .header("Range", "bytes=" + from + "-" + to)
                        .GET().build();
                HttpResponse<InputStream> resp = http.send(req,
                        HttpResponse.BodyHandlers.ofInputStream());
                int code = resp.statusCode();
                if (code == 416) {
                    try (InputStream ignored = resp.body()) {}
                    deleteRecursively(part);
                    continue;
                }
                if (code != 206) {
                    try (InputStream ignored = resp.body()) {}
                    if (code == 401 || code == 403 || code == 404) {
                        anyFailed.set(true);
                        return false;
                    }
                    sleepQuiet(500L * attempt);
                    continue;
                }
                long written = 0;
                try (InputStream in = resp.body();
                     OutputStream out = new BufferedOutputStream(
                             new FileOutputStream(part, existing > 0))) {
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    long remaining = length - existing;
                    while (remaining > 0
                            && (n = in.read(buf, 0, (int) Math.min(buf.length, remaining))) > 0) {
                        out.write(buf, 0, n);
                        written += n;
                        remaining -= n;
                        prog.setDone(idx, existing + written);
                    }
                }
                long size = part.exists() ? part.length() : 0;
                if (size > length) {
                    try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(part, "rw")) {
                        raf.setLength(length);
                    }
                    size = length;
                }
                if (size == length) {
                    prog.setDone(idx, length);
                    return true;
                }
            } catch (Throwable t) {
                if (attempt >= 4) break;
                sleepQuiet(500L * attempt);
            }
        }
        anyFailed.set(true);
        return false;
    }

    /** 启动 ActionBar 进度条刷新任务（主线程）。 */
    private void startProgressTask(Player p, DownloadProgress prog) {
        if (p == null || !p.isOnline()) return;
        final int[] taskId = {-1};
        taskId[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!prog.active || !p.isOnline()) {
                if (taskId[0] != -1) Bukkit.getScheduler().cancelTask(taskId[0]);
                return;
            }
            String bar = buildProgressBar(prog);
            if (!bar.isEmpty()) {
                p.spigot().sendMessage(
                        net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                        net.md_5.bungee.api.chat.TextComponent.fromLegacyText(bar));
            }
        }, 5L, 10L).getTaskId();
    }

    /** 构造 300 个 | 的进度条：已下载淡蓝(§b)、未下载灰(§7)，线程分段用深灰(§8)| 分隔。 */
    private static String buildProgressBar(DownloadProgress prog) {
        long[] totals = prog.segTotal;
        AtomicLongArray doneArr = prog.segDone;
        int n = totals.length;
        if (n <= 0) return "";
        final int BAR_LEN = 300;
        int content = BAR_LEN - (n - 1);
        if (content < n) content = n;
        int[] widths = new int[n];
        long sum = 0;
        for (long t : totals) sum += Math.max(0, t);
        if (sum <= 0) {
            int base = content / n;
            int rem = content % n;
            for (int i = 0; i < n; i++) widths[i] = base + (i < rem ? 1 : 0);
        } else {
            int used = 0;
            for (int i = 0; i < n; i++) {
                widths[i] = (int) Math.max(1, Math.round(
                        (double) content * Math.max(0, totals[i]) / sum));
                used += widths[i];
            }
            int guard = 0;
            while (used != content && guard++ < 10000) {
                if (used < content) {
                    int idx = 0;
                    for (int i = 1; i < n; i++) if (widths[i] > widths[idx]) idx = i;
                    widths[idx]++;
                    used++;
                } else {
                    int idx = -1;
                    for (int i = 0; i < n; i++) {
                        if (widths[i] > 1 && (idx < 0 || widths[i] > widths[idx])) idx = i;
                    }
                    if (idx < 0) break;
                    widths[idx]--;
                    used--;
                }
            }
        }
        StringBuilder sb = new StringBuilder(BAR_LEN + n * 8);
        for (int i = 0; i < n; i++) {
            long segTot = Math.max(0, totals[i]);
            long segDone = i < doneArr.length() ? Math.max(0, doneArr.get(i)) : 0;
            int filled = segTot <= 0 ? widths[i] : (int) Math.min(widths[i],
                    Math.round((double) widths[i] * Math.min(segDone, segTot) / segTot));
            if (filled > 0) {
                sb.append("§b");
                for (int k = 0; k < filled; k++) sb.append('|');
            }
            int empty = widths[i] - filled;
            if (empty > 0) {
                sb.append("§7");
                for (int k = 0; k < empty; k++) sb.append('|');
            }
            if (i < n - 1) sb.append("§8|");
        }
        return sb.toString();
    }

    /**
     * 断点续传下载：使用 Range 请求续传 {@code <dest>.part}，完成后原子移动到 dest。
     * 任何失败都会保留 .part 供下次续传。
     */
    private boolean downloadWithResume(String url, File dest, DownloadProgress prog) {
        File part = new File(dest.getParentFile(), dest.getName() + ".part");
        ensureDir(dest.getParentFile());
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                long existing = part.exists() ? part.length() : 0;
                if (prog != null) prog.setDone(0, existing);
                HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofMinutes(2))
                        .header("User-Agent", UA)
                        .header("Accept", "*/*");
                if (existing > 0) rb.header("Range", "bytes=" + existing + "-");
                HttpResponse<InputStream> resp = http.send(rb.GET().build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                int code = resp.statusCode();
                if (code == 416) {
                    // 范围无效：清除后重试
                    try (InputStream ignored = resp.body()) {}
                    deleteRecursively(part);
                    continue;
                }
                if (code / 100 != 2) {
                    try (InputStream ignored = resp.body()) {}
                    if (code == 401 || code == 403 || code == 404) return false;
                    sleepQuiet(500L * attempt);
                    continue;
                }
                boolean append = existing > 0 && code == 206;
                if (!append) {
                    existing = 0;
                    deleteRecursively(part);
                }
                long total = -1;
                String cr = resp.headers().firstValue("Content-Range").orElse(null);
                if (cr != null) {
                    int slash = cr.lastIndexOf('/');
                    if (slash >= 0) {
                        String t = cr.substring(slash + 1).trim();
                        if (!t.equals("*")) {
                            try { total = Long.parseLong(t); } catch (Exception ignored) {}
                        }
                    }
                } else {
                    long cl = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
                    if (cl >= 0) total = existing + cl;
                }
                long written = 0;
                try (InputStream in = resp.body();
                     OutputStream out = new BufferedOutputStream(
                             new FileOutputStream(part, append))) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        written += n;
                        if (prog != null) prog.setDone(0, existing + written);
                    }
                }
                long size = part.length();
                if (total >= 0 && size > total) {
                    deleteRecursively(part);
                    continue;
                }
                if (total < 0 || size == total) {
                    if (total < 0 && written == 0 && existing == 0) {
                        // 空文件不可信
                        deleteRecursively(part);
                        continue;
                    }
                    try {
                        Files.move(part.toPath(), dest.toPath(),
                                StandardCopyOption.REPLACE_EXISTING);
                    } catch (Exception e) {
                        return false;
                    }
                    return true;
                }
                // 数据不完整：下一轮用 Range 续传
            } catch (Throwable t) {
                if (attempt >= 4) return false;
                sleepQuiet(500L * attempt);
            }
        }
        return false;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ==================== 解压 + 扫描 ====================

    /** 从保留的 zip 重新解压并扫描（下载中断/放弃核查后可以再次进入核查）。 */
    public void rescanZip(Player p, String zipName) {
        String zipKey = keyForZip(zipName);
        ConfigurationSection meta = store.pendingDownload(zipKey);
        if (meta == null) {
            MessageUtil.sendError(p, "platform.msg.no-meta", "file", zipName);
            return;
        }
        File zip = store.zipFile(zipName);
        if (!zip.exists()) {
            MessageUtil.sendError(p, "platform.msg.zip-missing", "file", zipName);
            return;
        }
        Map<String, Object> metaMap = new LinkedHashMap<>();
        for (String k : meta.getKeys(false)) metaMap.put(k, meta.get(k));
        String expected = String.valueOf(meta.get("expectedSha256") == null
                ? "" : meta.get("expectedSha256"));
        String activeKey = p.getUniqueId() + "/rescan/" + zipName;
        if (!activeDownloads.add(activeKey)) {
            MessageUtil.sendError(p, "platform.msg.busy", "file", zipName);
            return;
        }
        MessageUtil.sendMessage(p, "platform.msg.scanning", "file", zipName);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String actual;
                try {
                    actual = sha256(zip);
                } catch (Exception e) {
                    sync(() -> MessageUtil.sendError(p, "platform.msg.integrity-fail",
                            "file", zipName));
                    return;
                }
                if (!expected.isEmpty() && !actual.equalsIgnoreCase(expected)) {
                    sync(() -> MessageUtil.sendError(p, "platform.msg.sha-mismatch",
                            "file", zipName, "expected", expected, "actual", actual));
                    return;
                }
                metaMap.put("actualSha256", actual);
                runExtractAndScan(p, zip, zipName, metaMap);
            } finally {
                activeDownloads.remove(activeKey);
            }
        });
    }

    private void runExtractAndScan(Player p, File zip, String zipName, Map<String, Object> meta) {
        String zipKey = keyForZip(zipName);
        ScanOutcome outcome;
        try {
            outcome = extractAndScan(zip, zipKey);
        } catch (Throwable t) {
            outcome = new ScanOutcome();
            outcome.ok = false;
            outcome.errorKey = "platform.msg.integrity-fail";
        }
        final ScanOutcome res = outcome;
        sync(() -> {
            if (!res.ok) {
                deleteRecursively(store.stagingRoot(zipKey));
                store.removePendingScan(zipKey);
                if ("platform.msg.already-exists".equals(res.errorKey)) {
                    MessageUtil.sendError(p, "platform.msg.already-exists",
                            "dungeon", res.dungeonName == null ? "?" : res.dungeonName);
                } else {
                    MessageUtil.sendError(p, res.errorKey == null
                                    ? "platform.msg.integrity-fail" : res.errorKey,
                            "file", zipName);
                }
                reopenZips(p);
                return;
            }
            // 保存待核查状态
            ConfigurationSection sec = store.createPendingScan(zipKey);
            sec.set("zipName", zipName);
            sec.set("dungeonName", res.dungeonName);
            sec.set("integrityOk", true);
            sec.set("hashOk", true);
            sec.set("unexpectedExt", res.unexpectedExt);
            sec.set("extrasAcknowledged", res.unexpectedExt.isEmpty());
            sec.set("nbtCount", res.nbtEntries.size());
            sec.set("nbtViewed", res.nbtEntries.isEmpty());
            List<Map<String, Object>> scripts = new ArrayList<>();
            for (String path : res.scriptPaths) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("path", path);
                m.put("shown", false);
                m.put("reviewed", false);
                scripts.add(m);
            }
            sec.set("scripts", scripts);
            sec.set("createdAt", System.currentTimeMillis());
            store.save();
            nbtCache.put(zipKey, new ArrayList<>(res.nbtEntries));

            // 若元数据中的地牢名与实际不同，补记
            if (meta != null) {
                meta.put("installed", false);
                meta.put("installedDungeon", res.dungeonName);
                meta.put("unexpected", res.unexpectedExt.size());
                meta.put("nbtCount", res.nbtEntries.size());
                meta.put("scriptCount", res.scriptPaths.size());
                store.setPendingDownload(zipKey, meta);
            }
            MessageUtil.sendMessage(p, "platform.msg.scan-done",
                    "dungeon", res.dungeonName,
                    "extras", res.unexpectedExt.size(),
                    "nbt", res.nbtEntries.size(),
                    "scripts", res.scriptPaths.size());
            plugin.getEditorGuiManager().openPlatformReview(p, zipKey);
        });
    }

    private void reopenZips(Player p) {
        if (p.isOnline()) plugin.getEditorGuiManager().openPlatformZips(p, 0);
    }

    private ScanOutcome extractAndScan(File zip, String zipKey) {
        ScanOutcome out = new ScanOutcome();
        out.zipName = zip.getName();
        File stageRoot = store.stagingRoot(zipKey);
        deleteRecursively(stageRoot);
        ensureDir(stageRoot);
        File extractDir = new File(stageRoot, "x");
        ensureDir(extractDir);

        String baseCanonical;
        try {
            baseCanonical = extractDir.getCanonicalPath();
        } catch (IOException e) {
            out.errorKey = "platform.msg.integrity-fail";
            return out;
        }

        int entries = 0;
        try (ZipFile zf = new ZipFile(zip)) {
            var en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                entries++;
                if (entries > 20000) {
                    out.errorKey = "platform.msg.integrity-fail";
                    return out;
                }
                String name = ze.getName().replace('\\', '/');
                if (name.isEmpty()) continue;
                if (name.startsWith("/") || name.contains("..")
                        || name.startsWith("~") || name.matches("^[A-Za-z]:.*")) {
                    out.errorKey = "platform.msg.integrity-fail";
                    return out;
                }
                File target = new File(extractDir, name);
                String canonical = target.getCanonicalPath();
                if (!canonical.equals(baseCanonical)
                        && !canonical.startsWith(baseCanonical + File.separator)) {
                    out.errorKey = "platform.msg.integrity-fail";
                    return out;
                }
                if (ze.isDirectory()) {
                    ensureDir(target);
                    continue;
                }
                ensureDir(target.getParentFile());
                try (InputStream in = zf.getInputStream(ze);
                     OutputStream os = new FileOutputStream(target)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
            }
        } catch (Throwable t) {
            // CRC 校验失败或压缩包损坏
            out.errorKey = "platform.msg.integrity-fail";
            return out;
        }

        // 找唯一的顶层地牢目录（含 config.yml）
        File[] top = extractDir.listFiles();
        List<File> dungeonDirs = new ArrayList<>();
        if (top != null) {
            for (File f : top) {
                if (!f.isDirectory() || f.getName().startsWith(".")
                        || f.getName().equals("__MACOSX")) continue;
                if (new File(f, "config.yml").isFile()) dungeonDirs.add(f);
            }
        }
        if (dungeonDirs.size() != 1) {
            out.errorKey = "platform.msg.integrity-fail";
            return out;
        }
        File dungeonDir = dungeonDirs.get(0);
        String dungeonName = dungeonDir.getName();
        out.dungeonName = dungeonName;
        if (HimDungeons.isReservedDirName(dungeonName)
                || dungeonName.contains("/") || dungeonName.contains("\\")) {
            out.errorKey = "platform.msg.integrity-fail";
            return out;
        }
        if (new File(store.dataFolder(), dungeonName).exists()) {
            out.errorKey = "platform.msg.already-exists";
            return out;
        }
        // 配置可解析性（完整性的一部分）
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(new File(dungeonDir, "config.yml"));
            if (cfg.getKeys(false).isEmpty()) {
                out.errorKey = "platform.msg.integrity-fail";
                return out;
            }
        } catch (Throwable t) {
            out.errorKey = "platform.msg.integrity-fail";
            return out;
        }

        // 意外扩展名扫描（扫描整个解压目录，包括顶层多出的文件）
        Set<String> unexpected = new LinkedHashSet<>();
        walkFiles(extractDir, f -> {
            String lower = f.getName().toLowerCase(Locale.ROOT);
            boolean hidden = f.getName().startsWith(".");
            if (hidden || lower.equals("thumbs.db") || lower.equals("desktop.ini")) {
                unexpected.add(relative(extractDir, f));
                return;
            }
            int dot = lower.lastIndexOf('.');
            String ext = dot >= 0 ? lower.substring(dot + 1) : "";
            if (!ALLOWED_EXT.contains(ext)) {
                unexpected.add(relative(extractDir, f));
            }
        });
        out.unexpectedExt = new ArrayList<>(unexpected);

        // 房间级配置中的方块实体列表 -> 可读 SNBT
        walkFiles(dungeonDir, f -> {
            if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".yml")
                    && !f.getName().toLowerCase(Locale.ROOT).endsWith(".yaml")) return;
            try {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                List<Map<?, ?>> list = y.getMapList("blockEntities");
                if (list == null || list.isEmpty()) return;
                String rel = relative(dungeonDir, f);
                for (Map<?, ?> m : list) {
                    if (m == null) continue;
                    int x = toInt(m.get("x"));
                    int yy = toInt(m.get("y"));
                    int z = toInt(m.get("z"));
                    String data = m.get("data") == null ? "" : String.valueOf(m.get("data"));
                    String snbt = decodeSnbt(data);
                    out.nbtEntries.add(new NbtEntry(rel, x, yy, z, snbt));
                }
            } catch (Throwable ignored) {
            }
        });

        // 脚本文件清单（需人工核查）
        walkFiles(dungeonDir, f -> {
            if (f.getName().toLowerCase(Locale.ROOT).endsWith(".himdsl")) {
                out.scriptPaths.add(relative(dungeonDir, f));
            }
        });
        Collections.sort(out.scriptPaths);
        out.ok = true;
        return out;
    }

    private static int toInt(Object o) {
        if (o instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(o).trim()); } catch (Exception e) { return 0; }
    }

    private static void walkFiles(File root, java.util.function.Consumer<File> consumer) {
        if (root == null || !root.exists()) return;
        File[] children = root.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) walkFiles(f, consumer);
            else consumer.accept(f);
        }
    }

    private static String relative(File root, File f) {
        try {
            return root.toPath().relativize(f.toPath()).toString().replace('\\', '/');
        } catch (Throwable t) {
            return f.getName();
        }
    }

    /** Base64 NBT -> 可读 SNBT（先按未压缩解析，再尝试 GZIP）。 */
    private static String decodeSnbt(String base64) {
        if (base64 == null || base64.isBlank()) return "(空)";
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64.trim());
        } catch (Throwable t) {
            try {
                raw = Base64.getMimeDecoder().decode(base64.trim());
            } catch (Throwable t2) {
                return "Base64 解码失败: " + t2.getMessage();
            }
        }
        try (NBTInputStream in = new NBTInputStream(new ByteArrayInputStream(raw))) {
            NamedTag nt = in.readTag(512);
            Tag<?> tag = nt.getTag();
            return SNBTUtil.toSNBT(tag);
        } catch (Throwable ignored) {
        }
        try (NBTInputStream in = new NBTInputStream(
                new GZIPInputStream(new ByteArrayInputStream(raw)))) {
            NamedTag nt = in.readTag(512);
            Tag<?> tag = nt.getTag();
            return SNBTUtil.toSNBT(tag);
        } catch (Throwable t) {
            return "NBT 解析失败: " + t.getMessage();
        }
    }

    // ==================== 核查状态与操作 ====================

    public File stagingDungeonDir(String zipKey, ConfigurationSection scan) {
        if (scan == null) return null;
        String dungeonName = scan.getString("dungeonName");
        if (dungeonName == null || dungeonName.isBlank()) return null;
        File x = new File(store.stagingRoot(zipKey), "x");
        return new File(x, dungeonName);
    }

    public List<NbtEntry> getNbtEntries(String zipKey) {
        List<NbtEntry> cached = nbtCache.get(zipKey);
        if (cached != null) return cached;
        ConfigurationSection scan = store.pendingScan(zipKey);
        if (scan == null) return Collections.emptyList();
        File dungeonDir = stagingDungeonDir(zipKey, scan);
        List<NbtEntry> out = new ArrayList<>();
        if (dungeonDir != null && dungeonDir.isDirectory()) {
            walkFiles(dungeonDir, f -> {
                String lower = f.getName().toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".yml") && !lower.endsWith(".yaml")) return;
                try {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                    List<Map<?, ?>> list = y.getMapList("blockEntities");
                    if (list == null || list.isEmpty()) return;
                    String rel = relative(dungeonDir, f);
                    for (Map<?, ?> m : list) {
                        if (m == null) continue;
                        out.add(new NbtEntry(rel, toInt(m.get("x")), toInt(m.get("y")),
                                toInt(m.get("z")), decodeSnbt(
                                m.get("data") == null ? "" : String.valueOf(m.get("data")))));
                    }
                } catch (Throwable ignored) {}
            });
        }
        nbtCache.put(zipKey, out);
        return out;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getScripts(ConfigurationSection scan) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (scan == null) return out;
        List<?> raw = scan.getList("scripts");
        if (raw == null) return out;
        for (Object o : raw) {
            if (o instanceof Map<?, ?> m) {
                Map<String, Object> copy = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    copy.put(String.valueOf(e.getKey()), e.getValue());
                }
                out.add(copy);
            }
        }
        return out;
    }

    public void setScripts(String zipKey, List<Map<String, Object>> scripts) {
        store.updatePendingScan(zipKey, sec -> sec.set("scripts", scripts));
    }

    public ConfigurationSection getScan(String zipKey) {
        return store.pendingScan(zipKey);
    }

    /** 返回尚未完成的核查项语言键列表（空 = 可以完成核查并安装）。 */
    public List<String> missingChecks(ConfigurationSection scan) {
        List<String> missing = new ArrayList<>();
        if (scan == null) {
            missing.add("platform.review.missing-scan");
            return missing;
        }
        if (!scan.getBoolean("integrityOk", false)) missing.add("platform.review.missing-integrity");
        if (!scan.getBoolean("hashOk", false)) missing.add("platform.review.missing-hash");
        List<String> extras = scan.getStringList("unexpectedExt");
        if (!extras.isEmpty() && !scan.getBoolean("extrasAcknowledged", false)) {
            missing.add("platform.review.missing-extras");
        }
        if (scan.getInt("nbtCount", 0) > 0 && !scan.getBoolean("nbtViewed", false)) {
            missing.add("platform.review.missing-nbt");
        }
        List<Map<String, Object>> scripts = getScripts(scan);
        int unreviewed = 0;
        for (Map<String, Object> s : scripts) {
            if (!Boolean.TRUE.equals(s.get("reviewed"))) unreviewed++;
        }
        if (unreviewed > 0) missing.add("platform.review.missing-scripts:" + unreviewed);
        return missing;
    }

    /** 完成核查：把暂存目录移动到数据目录并标记通过（保留 zip，等待确认删除）。 */
    public boolean completeInstall(Player p, String zipKey) {
        ConfigurationSection scan = store.pendingScan(zipKey);
        if (scan == null) {
            MessageUtil.sendError(p, "platform.msg.no-pending", "key", zipKey);
            return false;
        }
        if (!missingChecks(scan).isEmpty()) {
            MessageUtil.sendError(p, "platform.msg.not-complete");
            return false;
        }
        String dungeonName = scan.getString("dungeonName");
        String zipName = scan.getString("zipName");
        File stagingDir = stagingDungeonDir(zipKey, scan);
        if (dungeonName == null || stagingDir == null || !stagingDir.isDirectory()) {
            MessageUtil.sendError(p, "platform.msg.staging-missing");
            return false;
        }
        File dest = new File(store.dataFolder(), dungeonName);
        if (dest.exists()) {
            MessageUtil.sendError(p, "platform.msg.already-exists", "dungeon", dungeonName);
            return false;
        }
        try {
            Files.move(stagingDir.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (Throwable t) {
            try {
                Files.move(stagingDir.toPath(), dest.toPath());
            } catch (Throwable t2) {
                MessageUtil.sendError(p, "platform.msg.install-fail", "error", t2.getMessage());
                return false;
            }
        }
        deleteRecursively(store.stagingRoot(zipKey));
        nbtCache.remove(zipKey);

        ConfigurationSection meta = store.pendingDownload(zipKey);
        String packName = meta == null ? dungeonName : meta.getString("packName", dungeonName);
        String version = meta == null ? "" : meta.getString("version", "");
        String sha = meta == null ? "" : meta.getString("actualSha256", "");
        store.markDungeonVerified(dungeonName, "platform", packName, version, sha);
        store.removePendingScan(zipKey);
        store.updatePendingDownload(zipKey, sec -> {
            sec.set("installed", true);
            sec.set("installedDungeon", dungeonName);
        });
        try {
            RoomConfigReader.invalidate(dungeonName);
            ConfigUtil.refreshStructureWeights(dungeonName);
        } catch (Throwable ignored) {}

        MessageUtil.sendMessage(p, "platform.msg.installed", "dungeon", dungeonName);
        MessageUtil.sendMessage(p, "platform.msg.delete-zip-confirm", "file", zipName);
        plugin.getEditorGuiManager().openPlatformReview(p, zipKey);
        return true;
    }

    /** 确认核查完成后删除保留的 zip。 */
    public boolean finishDeleteZip(Player p, String zipKey) {
        String zipName = zipKey.replace('~', '.'); // 兜底：优先取元数据中的真实文件名
        ConfigurationSection meta = store.pendingDownload(zipKey);
        if (meta != null && meta.getString("zipName") != null) {
            zipName = meta.getString("zipName");
        }
        File zip = store.zipFile(zipName);
        deleteRecursively(zip);
        deleteDownloadParts(zip);
        deleteRecursively(store.stagingRoot(zipKey));
        store.removePendingScan(zipKey);
        store.removePendingDownload(zipKey);
        nbtCache.remove(zipKey);
        MessageUtil.sendMessage(p, "platform.msg.zip-deleted", "file", zipName);
        return true;
    }

    /** 放弃核查：删除解压内容，只保留 zip。 */
    public void abortScan(Player p, String zipKey) {
        String zipName = zipKey.replace('~', '.');
        ConfigurationSection meta = store.pendingDownload(zipKey);
        if (meta != null && meta.getString("zipName") != null) {
            zipName = meta.getString("zipName");
        }
        deleteRecursively(store.stagingRoot(zipKey));
        store.removePendingScan(zipKey);
        store.updatePendingDownload(zipKey, sec -> sec.set("installed", false));
        nbtCache.remove(zipKey);
        MessageUtil.sendMessage(p, "platform.msg.aborted", "file", zipName);
    }

    public void deleteZipDirect(Player p, String zipName) {
        String zipKey = keyForZip(zipName);
        File zip = store.zipFile(zipName);
        deleteRecursively(store.stagingRoot(zipKey));
        deleteRecursively(zip);
        deleteDownloadParts(zip);
        store.removePendingScan(zipKey);
        store.removePendingDownload(zipKey);
        nbtCache.remove(zipKey);
        MessageUtil.sendMessage(p, "platform.msg.zip-deleted", "file", zipName);
    }

    // ==================== 生成地牢包与 pack.yml ====================

    public static final class PackBuildResult {
        public final File zipFile;
        public final File packFile;
        public final String sha256;
        public final String packName;
        public final String version;

        PackBuildResult(File zipFile, File packFile, String sha256, String packName, String version) {
            this.zipFile = zipFile;
            this.packFile = packFile;
            this.sha256 = sha256;
            this.packName = packName;
            this.version = version;
        }
    }

    public PackBuildResult generatePack(String dungeon, String packName, String zipFileName,
                                        String version, String description) throws Exception {
        File dungeonDir = new File(plugin.getDataFolder(), dungeon);
        if (!HimDungeons.isDungeonDir(dungeonDir)) {
            throw new IllegalArgumentException("not a dungeon: " + dungeon);
        }
        String safeDungeon = dungeon.replaceAll("[^A-Za-z0-9_.-]", "_");
        String name = trimTo(packName, safeDungeon);
        String fileName = sanitizeZipName(zipFileName, safeDungeon);
        String ver = trimTo(version, "1.0.0");
        String desc = description == null ? "" : description.trim();
        if (desc.length() > 512) desc = desc.substring(0, 512);

        File outDir = store.exportsDir();
        ensureDir(outDir);
        File tmp = new File(outDir, fileName + ".tmp");
        File dst = new File(outDir, fileName);
        deleteRecursively(tmp);
        byte[] buf = new byte[8192];
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(tmp)), StandardCharsets.UTF_8)) {
            zos.setLevel(6);
            zipDungeonDir(zos, dungeonDir, dungeonDir, safeDungeon, buf);
        }
        String sha;
        try {
            sha = sha256(tmp);
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            deleteRecursively(tmp);
            throw e;
        }

        File packFile = new File(outDir, "pack.yml");
        List<PackEntry> entries = new ArrayList<>();
        if (packFile.isFile()) {
            List<PackEntry> old = parsePackYml(new String(
                    Files.readAllBytes(packFile.toPath()), StandardCharsets.UTF_8));
            if (old != null) entries.addAll(old);
        }
        entries.removeIf(e -> e.assetName().equalsIgnoreCase(fileName));
        entries.add(new PackEntry(name, fileName, sha, ver, desc));
        writePackFile(packFile, entries);
        return new PackBuildResult(dst, packFile, sha, name, ver);
    }

    private static void zipDungeonDir(ZipOutputStream zos, File root, File cur,
                                      String prefix, byte[] buf) throws IOException {
        File[] files = cur.listFiles();
        if (files == null) return;
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File f : files) {
            if (f.isDirectory()) {
                if (cur.equals(root) && f.getName().equalsIgnoreCase("exports")) continue;
                zipDungeonDir(zos, root, f, prefix, buf);
            } else if (f.isFile()) {
                String rel = root.toPath().relativize(f.toPath()).toString()
                        .replace(File.separatorChar, '/');
                ZipEntry ze = new ZipEntry(prefix + "/" + rel);
                ze.setTime(f.lastModified());
                zos.putNextEntry(ze);
                try (InputStream in = Files.newInputStream(f.toPath())) {
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
            }
        }
    }

    private static void writePackFile(File file, List<PackEntry> entries) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (PackEntry e : entries) {
            sb.append("- name: ").append(yamlQuote(e.name)).append('\n');
            sb.append("  file: ").append(yamlQuote(e.assetName())).append('\n');
            sb.append("  sha256: ").append(yamlQuote(e.sha256)).append('\n');
            sb.append("  version: ").append(yamlQuote(e.version)).append('\n');
            sb.append("  description: ").append(yamlQuote(e.description)).append('\n');
        }
        Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String yamlQuote(String s) {
        if (s == null) s = "";
        return "'" + s.replace("'", "''").replace("\r", " ").replace("\n", " ") + "'";
    }

    private static String trimTo(String s, String fallback) {
        String t = s == null ? "" : s.trim();
        return t.isEmpty() ? fallback : t;
    }

    private static String sanitizeZipName(String raw, String fallback) {
        String s = raw == null ? "" : raw.trim().replace('\\', '/');
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        s = s.replaceAll("[^A-Za-z0-9_.-]", "_");
        if (s.isEmpty() || s.equals(".") || s.equals("..")) s = fallback + ".zip";
        if (!s.toLowerCase(Locale.ROOT).endsWith(".zip")) s += ".zip";
        return s;
    }

    // ==================== 对外查询 ====================

    public boolean isDungeonVerified(String dungeon) {
        return store.isDungeonVerified(dungeon);
    }

    public PlatformStore store() {
        return store;
    }

    public String readStagingScript(String zipKey, ConfigurationSection scan, String relPath) {
        File dungeonDir = stagingDungeonDir(zipKey, scan);
        if (dungeonDir == null) return "";
        File f = new File(dungeonDir, relPath);
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "读取失败: " + e.getMessage();
        }
    }
}
