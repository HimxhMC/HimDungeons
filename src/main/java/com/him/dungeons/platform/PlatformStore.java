package com.him.dungeons.platform;

import com.him.dungeons.HimDungeons;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 开放平台的持久化状态：
 * <ul>
 *   <li>{@code dungeons.<name>}：地牢扫描/核查状态（verified 为 true 才允许启动）</li>
 *   <li>{@code pendingDownloads.<zip>}：下载的 zip 元数据（仅保留 zip 时可重新解压核查）</li>
 *   <li>{@code pendingScans.<zip>}：解压后的待核查状态（完整性、异常扩展名、NBT 查看、脚本人工核查）</li>
 * </ul>
 *
 * <p>状态写入磁盘 {@code plugins/HimDungeons/platform/scan-status.yml}，
 * 重启服务端或切换/覆盖配置开关都不会清空，也不能绕过核查限制。</p>
 */
public final class PlatformStore {

    private static PlatformStore instance;

    private final File dataFolder;
    private final File platformDir;
    private final File downloadsDir;
    private final File stagingDir;
    private final File exportsDir;
    private final File statusFile;
    private final YamlConfiguration yaml;

    private PlatformStore(HimDungeons plugin) {
        this.dataFolder = plugin.getDataFolder();
        this.platformDir = new File(dataFolder, "platform");
        this.downloadsDir = new File(platformDir, "downloads");
        this.stagingDir = new File(platformDir, "staging");
        this.exportsDir = new File(platformDir, "exports");
        this.statusFile = new File(platformDir, "scan-status.yml");
        ensureDir(platformDir);
        ensureDir(downloadsDir);
        ensureDir(stagingDir);
        ensureDir(exportsDir);
        this.yaml = statusFile.exists()
                ? YamlConfiguration.loadConfiguration(statusFile)
                : new YamlConfiguration();
        migrateExistingOnce();
    }

    public static synchronized void init(HimDungeons plugin) {
        instance = new PlatformStore(plugin);
    }

    public static PlatformStore get() {
        return instance;
    }

    private static void ensureDir(File dir) {
        if (!dir.exists() && !dir.mkdirs()) {
            try { dir.mkdir(); } catch (Throwable ignored) {}
        }
    }

    /**
     * 仅首次启用平台功能时，把用户已有的地牢自动标记为通过。
     * 迁移标记持久化后，之后手工拷入的新地牢不会被当作“已有”自动放行，
     * 避免通过重启/切换服务器绕过扫描限制。
     */
    private void migrateExistingOnce() {
        if (yaml.getBoolean("migrationDone", false)) return;
        File[] dirs = dataFolder.listFiles(File::isDirectory);
        if (dirs != null) {
            for (File dir : dirs) {
                if (!HimDungeons.isDungeonDir(dir)) continue;
                ConfigurationSection sec = yaml.createSection("dungeons." + dir.getName());
                sec.set("verified", true);
                sec.set("source", "existing");
                sec.set("verifiedAt", System.currentTimeMillis());
            }
        }
        yaml.set("migrationDone", true);
        save();
    }

    // ==================== 目录 ====================

    public File platformDir() { return platformDir; }
    public File downloadsDir() { return downloadsDir; }
    public File stagingDir() { return stagingDir; }
    public File exportsDir() { return exportsDir; }
    public File dataFolder() { return dataFolder; }

    public List<String> listZipNames() {
        File[] files = downloadsDir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".zip"));
        List<String> out = new ArrayList<>();
        if (files != null) for (File f : files) out.add(f.getName());
        out.sort(String::compareTo);
        return out;
    }

    public File zipFile(String zipName) {
        return new File(downloadsDir, zipName);
    }

    public File stagingRoot(String zipKey) {
        return new File(stagingDir, zipKey);
    }

    // ==================== 地牢放行状态 ====================

    public synchronized boolean isDungeonVerified(String dungeon) {
        if (dungeon == null) return false;
        ConfigurationSection sec = yaml.getConfigurationSection("dungeons." + dungeon);
        return sec != null && sec.getBoolean("verified", false);
    }

    public synchronized String dungeonStatus(String dungeon) {
        if (dungeon == null) return "unverified";
        ConfigurationSection sec = yaml.getConfigurationSection("dungeons." + dungeon);
        if (sec == null || !sec.getBoolean("verified", false)) return "unverified";
        return "verified";
    }

    public synchronized String dungeonSource(String dungeon) {
        ConfigurationSection sec = yaml.getConfigurationSection("dungeons." + dungeon);
        return sec == null ? null : sec.getString("source");
    }

    public synchronized void markDungeonVerified(String dungeon, String source,
                                                 String packName, String version, String sha256) {
        ConfigurationSection sec = yaml.createSection("dungeons." + dungeon);
        sec.set("verified", true);
        sec.set("source", source);
        sec.set("verifiedAt", System.currentTimeMillis());
        if (packName != null) sec.set("packName", packName);
        if (version != null) sec.set("version", version);
        if (sha256 != null) sec.set("sha256", sha256);
        save();
    }

    public synchronized void setDungeonUnverified(String dungeon, String source) {
        ConfigurationSection sec = yaml.createSection("dungeons." + dungeon);
        sec.set("verified", false);
        sec.set("source", source);
        save();
    }

    public synchronized List<String> allDungeonNamesWithStatus() {
        File[] dirs = dataFolder.listFiles(File::isDirectory);
        List<String> out = new ArrayList<>();
        if (dirs != null) {
            for (File dir : dirs) {
                if (HimDungeons.isDungeonDir(dir)) out.add(dir.getName());
            }
        }
        out.sort(String::compareTo);
        return out;
    }

    // ==================== 待核查（解压后） ====================

    public synchronized ConfigurationSection pendingScan(String zipKey) {
        if (zipKey == null) return null;
        return yaml.getConfigurationSection("pendingScans." + zipKey);
    }

    public synchronized boolean hasPendingScan(String zipKey) {
        return pendingScan(zipKey) != null;
    }

    public synchronized ConfigurationSection createPendingScan(String zipKey) {
        yaml.set("pendingScans." + zipKey, null);
        ConfigurationSection sec = yaml.createSection("pendingScans." + zipKey);
        save();
        return sec;
    }

    public synchronized void updatePendingScan(String zipKey, java.util.function.Consumer<ConfigurationSection> mutator) {
        ConfigurationSection sec = yaml.getConfigurationSection("pendingScans." + zipKey);
        if (sec == null) return;
        mutator.accept(sec);
        save();
    }

    public synchronized void removePendingScan(String zipKey) {
        if (zipKey == null) return;
        yaml.set("pendingScans." + zipKey, null);
        save();
    }

    // ==================== 下载记录（保留 zip） ====================

    public synchronized ConfigurationSection pendingDownload(String zipKey) {
        if (zipKey == null) return null;
        return yaml.getConfigurationSection("pendingDownloads." + zipKey);
    }

    public synchronized void setPendingDownload(String zipKey, java.util.Map<String, Object> data) {
        yaml.set("pendingDownloads." + zipKey, null);
        ConfigurationSection sec = yaml.createSection("pendingDownloads." + zipKey);
        for (java.util.Map.Entry<String, Object> e : data.entrySet()) {
            if (e.getValue() != null) sec.set(e.getKey(), e.getValue());
        }
        save();
    }

    public synchronized void updatePendingDownload(String zipKey, java.util.function.Consumer<ConfigurationSection> mutator) {
        ConfigurationSection sec = yaml.getConfigurationSection("pendingDownloads." + zipKey);
        if (sec == null) return;
        mutator.accept(sec);
        save();
    }

    public synchronized void removePendingDownload(String zipKey) {
        if (zipKey == null) return;
        yaml.set("pendingDownloads." + zipKey, null);
        save();
    }

    public synchronized void save() {
        try {
            ensureDir(platformDir);
            yaml.save(statusFile);
        } catch (IOException e) {
            HimDungeons.getInstance().getLogger()
                    .warning("[OpenPlatform] 保存扫描状态失败: " + e.getMessage());
        }
    }

    public synchronized YamlConfiguration raw() {
        return yaml;
    }

    public synchronized List<String> pendingScanKeys() {
        ConfigurationSection sec = yaml.getConfigurationSection("pendingScans");
        return sec == null ? Collections.emptyList() : new ArrayList<>(sec.getKeys(false));
    }
}
