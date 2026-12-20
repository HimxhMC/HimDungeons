package com.him.dungeons.util;

import com.him.dungeons.HimDungeons;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多语言消息管理器。
 *
 * <p>职责：
 * <ul>
 *   <li>从 {@code plugins/HimDungeons/lang/<code>.yml} 加载全部语言</li>
 *   <li>查询时按 {@code 当前语言 → en_US → 全部语言 → key 原文} 回退</li>
 *   <li>{@code &} → {@code §} 颜色码转换</li>
 *   <li>{@code %name%} 占位符替换，{@code %%} 转义为字面 {@code %}</li>
 *   <li>客户端 locale 自动匹配（需在 config.yml 开启 {@code language.useClientLocale}）</li>
 *   <li>msgPrefix 读取与颜色缓存</li>
 * </ul>
 *
 * <p>语言文件缺失某个 key 时：
 * 首次访问记录一条 WARN（避免刷屏），返回 key 原文给玩家看，
 * 便于管理员直接定位缺失项。</p>
 */
public final class LanguageManager {

    private static HimDungeons plugin;
    private static String defaultLang = "en_US";
    private static boolean useClientLocale = false;
    private static String rawPrefix = "";
    private static String coloredPrefix = "";

    private static final Map<String, Map<String, String>> LANGS = new ConcurrentHashMap<>();
    /** jar 内置语言（按语言分开，文件写不进去时的最终回退） */
    private static final Map<String, Map<String, String>> BUNDLED = new ConcurrentHashMap<>();
    private static final Set<String> WARNED_MISSING = ConcurrentHashMap.newKeySet();

    private LanguageManager() {}

    // ==================== 初始化 / 重载 ====================

    public static void init(HimDungeons p) {
        plugin = p;
        reload();
    }

    public static void reload() {
        LANGS.clear();
        WARNED_MISSING.clear();
        if (plugin == null) return;

        defaultLang = ConfigUtil.getGlobalLang();
        useClientLocale = ConfigUtil.isUseClientLocale();

        File langDir = new File(plugin.getDataFolder(), "lang");
        if (!langDir.exists() && !langDir.mkdirs()) {
            plugin.getLogger().warning("[i18n] 无法创建语言目录: " + langDir.getPath());
        }

        ensureLangFile(defaultLang);
        migrateLangFiles();
        loadBundled();

        File[] files = langDir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String code = f.getName().substring(0, f.getName().length() - 4);
                try {
                    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
                    Map<String, String> flat = new HashMap<>();
                    flatten(yaml, "", flat);
                    LANGS.put(code, flat);
                } catch (Exception e) {
                    plugin.getLogger().warning("[i18n] 加载语言文件失败: " + f.getName() + " - " + e.getMessage());
                }
            }
        }

        if (LANGS.isEmpty()) {
            plugin.getLogger().warning("[i18n] 未找到任何语言文件，所有消息将回退为 key 原文");
        } else if (!LANGS.containsKey(defaultLang)) {
            plugin.getLogger().warning("[i18n] 默认语言 '" + defaultLang
                    + "' 未找到，可用: " + LANGS.keySet());
        }

        // 前缀（msgPrefix 在本次启用）
        String p = ConfigUtil.getGlobalMsgPrefix();
        if (p == null) p = "";
        rawPrefix = p;
        coloredPrefix = p.isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', p);
    }

    // ==================== 查询 ====================

    /** 语言文件内置版本，升级时递增 */
    private static final int LANG_VERSION = 26;

    /** 语言文件不存在时从 jar 释放 */
    private static void ensureLangFile(String code) {
        File f = new File(new File(plugin.getDataFolder(), "lang"), code + ".yml");
        if (!f.exists() && plugin.getResource("lang/" + code + ".yml") != null) {
            plugin.saveResource("lang/" + code + ".yml", false);
        }
    }

    /**
     * 升级后自动补齐语言文件缺失的 key（只新增，不覆盖用户已改内容），
     * 解决“必须删掉 lang 文件才能看到新提示”的问题。
     */
    public static void migrateLangFiles() {
        try {
            File langDir = new File(plugin.getDataFolder(), "lang");
            File versionFile = new File(langDir, ".lang-version");
            int installed = 0;
            if (versionFile.exists()) {
                try {
                    installed = Integer.parseInt(
                            new String(java.nio.file.Files.readAllBytes(versionFile.toPath()),
                                    java.nio.charset.StandardCharsets.UTF_8).trim());
                } catch (Exception ignored) {
                }
            }
            int total = 0;
            for (String code : new String[]{"zh_CN", "en_US"}) {
                java.io.InputStream in = plugin.getResource("lang/" + code + ".yml");
                if (in == null) continue;

                YamlConfiguration bundled;
                try (java.io.InputStream closeable = in) {
                    bundled = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                            closeable, java.nio.charset.StandardCharsets.UTF_8));
                }
                File userFile = new File(langDir, code + ".yml");
                YamlConfiguration user = YamlConfiguration.loadConfiguration(userFile);
                int added = mergeMissing(bundled, user, "");
                if (added > 0) user.save(userFile);
                total += added;
            }

            // 用独立版本文件，避免重写 config.yml 丢失注释
            java.nio.file.Files.write(versionFile.toPath(),
                    String.valueOf(LANG_VERSION).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            plugin.getLogger().info("[i18n] 语言文件已补齐 " + total
                    + " 个缺失条目（lang-version " + installed + " -> " + LANG_VERSION + "）");
        } catch (Throwable t) {
            plugin.getLogger().warning("[i18n] 语言文件迁移失败: " + t.getMessage());
        }
    }

    /** 把 jar 内置语言读进内存，作为最终回退 */
    private static void loadBundled() {
        for (String code : new String[]{"zh_CN", "en_US"}) {
            java.io.InputStream in = plugin.getResource("lang/" + code + ".yml");
            if (in == null) continue;
            try (java.io.InputStream closeable = in) {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(closeable, java.nio.charset.StandardCharsets.UTF_8));
                Map<String, String> flat = new HashMap<>();
                flatten(y, "", flat);
                BUNDLED.computeIfAbsent(code, k -> new HashMap<>()).putAll(flat);
            } catch (Exception ignored) {
            }
        }
    }

    private static int mergeMissing(ConfigurationSection src, ConfigurationSection dst, String prefix) {
        int added = 0;
        for (String key : src.getKeys(false)) {
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            if (src.isConfigurationSection(key)) {
                ConfigurationSection child = dst.isConfigurationSection(key)
                        ? dst.getConfigurationSection(key) : dst.createSection(key);
                added += mergeMissing(src.getConfigurationSection(key), child, path);
            } else if (!dst.contains(path)) {
                dst.set(path, src.get(key));
                added++;
            }
        }
        return added;
    }

    public static String getPrefix() {
        return coloredPrefix;
    }

    /** 不依赖玩家的全局取值（控制台 / 内置 HimDSL 用） */
    public static String getGlobal(String key, String fallback) {
        String text = lookup(defaultLang, key);
        if (text == null) text = lookup("en_US", key);
        if (text == null) {
            Map<String, String> b = BUNDLED.get(defaultLang);
            if (b != null) text = b.get(key);
        }
        if (text == null) {
            for (Map<String, String> map : LANGS.values()) {
                String v = map.get(key);
                if (v != null) { text = v; break; }
            }
        }
        if (text == null) {
            if (WARNED_MISSING.add(key) && plugin != null) {
                plugin.getLogger().warning("[i18n] Missing lang key: " + key);
            }
            return fallback;
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public static String getRawPrefix() {
        return rawPrefix;
    }

    public static boolean isUseClientLocale() {
        return useClientLocale;
    }

    /** 使用默认语言查询 */
    public static String get(String key, Object... kv) {
        return getInternal(defaultLang, key, kv);
    }

    /** 使用玩家客户端 locale（若开启）或默认语言查询 */
    public static String get(Player player, String key, Object... kv) {
        return getInternal(resolveLang(player), key, kv);
    }

    // ==================== 内部实现 ====================

    private static String getInternal(String lang, String key, Object... kv) {
        if (key == null || key.isEmpty()) return "";
        String text = lookup(lang, key);
        if (text == null) text = lookup("en_US", key);
        if (text == null) {
            for (Map<String, String> map : LANGS.values()) {
                String v = map.get(key);
                if (v != null) { text = v; break; }
            }
        }
        // 最终回退：jar 内置语言（文件只读 / 写入失败时也不会 Missing key）
        Map<String, String> bundled = BUNDLED.get(lang);
        if (text == null && bundled != null) text = bundled.get(key);
        if (text == null && !"en_US".equals(lang)) {
            Map<String, String> en = BUNDLED.get("en_US");
            if (en != null) text = en.get(key);
        }
        if (text == null) {
            if (WARNED_MISSING.add(key) && plugin != null) {
                plugin.getLogger().warning("[i18n] Missing lang key: " + key);
            }
            return key;
        }
        text = ChatColor.translateAlternateColorCodes('&', text);
        return replacePlaceholders(text, kv);
    }

    private static String replacePlaceholders(String text, Object... kv) {
        if (kv == null || kv.length == 0) {
            return text.replace("%%", "%");
        }
        String result = text;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String k = String.valueOf(kv[i]);
            Object v = kv[i + 1];
            String val = (v == null) ? "null" : String.valueOf(v);
            result = result.replace("%" + k + "%", val);
        }
        return result.replace("%%", "%");
    }

    private static String resolveLang(Player player) {
        if (!useClientLocale || player == null) return defaultLang;
        try {
            String locale = player.getLocale();
            if (locale == null || locale.isEmpty()) return defaultLang;
            if (LANGS.containsKey(locale)) return locale;
            for (String code : LANGS.keySet()) {
                if (code.equalsIgnoreCase(locale)) return code;
            }
            String langPart = locale.split("_")[0].toLowerCase();
            for (String code : LANGS.keySet()) {
                if (code.toLowerCase().startsWith(langPart + "_")
                        || code.equalsIgnoreCase(langPart)) {
                    return code;
                }
            }
        } catch (Throwable ignored) {}
        return defaultLang;
    }

    private static String lookup(String lang, String key) {
        if (lang == null) return null;
        Map<String, String> map = LANGS.get(lang);
        return map == null ? null : map.get(key);
    }

    private static void flatten(ConfigurationSection sec, String prefix, Map<String, String> out) {
        for (String key : sec.getKeys(false)) {
            Object val = sec.get(key);
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            if (val instanceof ConfigurationSection s) {
                flatten(s, fullKey, out);
            } else if (val != null) {
                out.put(fullKey, String.valueOf(val));
            }
        }
    }
}