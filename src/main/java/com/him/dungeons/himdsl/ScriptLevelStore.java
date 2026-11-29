package com.him.dungeons.himdsl;

import com.him.dungeons.himdsl.HimDslEmbedded;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.himdsl.runtime.SecurityLevel;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 脚本权限层级存储（内置 HimDSL 专用）。
 *
 * <p>键为脚本的规范化绝对路径，值为 {@link SecurityLevel}。
 * 与 {@code config.yml} 里的 {@code security.per-script} 互补：
 * 后者按脚本相对路径 glob 匹配，本类用于 GUI 里对单个文件右键切换层级。</p>
 */
public final class ScriptLevelStore {

    private static final ScriptLevelStore INSTANCE = new ScriptLevelStore();

    private final Map<String, SecurityLevel> levels = new ConcurrentHashMap<>();
    private volatile File file;
    private boolean loaded;

    private ScriptLevelStore() {
        this.file = resolveFile();
    }

    private static File resolveFile() {
        File base = HimDslEmbedded.workingDirectory();
        if (base != null) return new File(base, "script-levels.yml");
        // 原生 HimDSL 生效时没有内置工作目录，退回插件数据目录，保证 GUI 右键依然可用
        if (HimDungeons.getInstance() != null) {
            return new File(HimDungeons.getInstance().getDataFolder(), "script-levels.yml");
        }
        return null;
    }

    public static ScriptLevelStore get() { return INSTANCE; }

    public synchronized void reload() {
        levels.clear();
        loaded = true;
        if (file == null) file = resolveFile();
        if (file == null || !file.exists()) return;
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            // 用 list<map> 而不是 map<path,level>：YAML 的 set(path,..) 会把 key 里的 '.' 当层级分隔符
            for (Map<?, ?> m : yaml.getMapList("levels")) {
                Object p = m.get("path");
                Object lv = m.get("level");
                if (p == null || lv == null) continue;
                levels.put(String.valueOf(p), SecurityLevel.parse(String.valueOf(lv)));
            }
        } catch (Exception ignored) {
        }
    }

    private void ensureLoaded() {
        if (!loaded) reload();
    }

    /** 该脚本的显式层级；未设置返回 null */
    public SecurityLevel levelFor(File script) {
        if (script == null) return null;
        ensureLoaded();
        return levels.get(key(script));
    }

    /** 显式设置层级并落盘 */
    public synchronized boolean setLevel(File script, SecurityLevel level) {
        if (script == null || level == null) return false;
        ensureLoaded();
        levels.put(key(script), level);
        return save();
    }

    /** 循环切换到下一层级（TRUSTED → NORMAL → SANDBOX → TRUSTED） */
    public synchronized SecurityLevel cycle(File script) {
        ensureLoaded();
        SecurityLevel cur = levels.get(key(script));
        SecurityLevel next = switch (cur == null ? SecurityLevel.NORMAL : cur) {
            case TRUSTED -> SecurityLevel.NORMAL;
            case NORMAL -> SecurityLevel.SANDBOX;
            case SANDBOX -> SecurityLevel.TRUSTED;
        };
        levels.put(key(script), next);
        save();
        return next;
    }

    private synchronized boolean save() {
        if (file == null) file = resolveFile();
        if (file == null) return false;
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.options().header(
                    "HimDSL 单文件权限层级（由 /dg edit → 脚本列表 右键切换）\n"
                    + "trusted  = 完全放行（危险类仍被硬拦截）\n"
                    + "normal   = 默认\n"
                    + "sandbox  = 仅读文件 / sleep / PAPI 读取");
            List<Map<String, String>> list = new ArrayList<>();
            for (Map.Entry<String, SecurityLevel> e : levels.entrySet()) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("path", e.getKey());
                row.put("level", e.getValue().name().toLowerCase());
                list.add(row);
            }
            yaml.set("levels", list);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) return false;
            yaml.save(file);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String key(File script) {
        try {
            return script.getCanonicalFile().getPath();
        } catch (Exception e) {
            return script.getAbsolutePath();
        }
    }
}