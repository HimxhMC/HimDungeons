package com.him.dungeons.himdsl;

import com.him.dungeons.himdsl.HimDslEmbedded;

import com.him.dungeons.HimDungeons;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;

/**
 * HimDSL 双后端桥接。
 *
 * <p>设计目标：内置实现与原生 HimDSL 插件永不冲突。</p>
 * <ul>
 *   <li>类隔离：内置代码整体位于 {@code com.him.dungeons.himdsl}，ANTLR 运行时位于
 *       {@code com.him.dungeons.libs.antlr}，与原生插件的 {@code com.himdsl.*} 无交集；</li>
 *   <li>命令隔离：HimDungeons 的 plugin.yml 不声明 {@code himdsl} 命令，避免与原生插件抢命令；</li>
 *   <li>数据隔离：内置脚本位于 {@code plugins/HimDungeons/himdsl/}，原生位于
 *       {@code plugins/HimDSL/}；</li>
 *   <li>优先级：原生插件存在且启用时，所有读写都走原生 API，内置运行时不初始化，
 *       因此不会出现两个事件监听器 / 两套调度器同时跑脚本的情况。</li>
 * </ul>
 */
public final class HimDslBridge {

    private HimDslBridge() {}

    /** 原生 HimDSL 插件是否已安装并启用 */
    public static boolean isNativeInstalled() {
        Plugin p = Bukkit.getPluginManager().getPlugin("HimDSL");
        return p != null && p.isEnabled();
    }

    /** 内置运行时是否可用（原生缺席时才为真） */
    public static boolean isEmbeddedActive() {
        return !isNativeInstalled() && HimDslEmbedded.isInitialized();
    }

    public static boolean isAvailable() {
        return isNativeInstalled() || HimDslEmbedded.isInitialized();
    }

    /** 当前生效的后端名称，用于提示 */
    public static String backendName() {
        return isNativeInstalled() ? "native" : (HimDslEmbedded.isInitialized() ? "embedded" : "none");
    }

    /** 脚本根目录（原生优先） */
    public static File scriptRoot() {
        if (isNativeInstalled()) {
            Plugin p = Bukkit.getPluginManager().getPlugin("HimDSL");
            if (p != null) return p.getDataFolder();
        }
        return HimDslEmbedded.workingDirectory();
    }

    // ==================== 原生 API（反射，避免类加载耦合） ====================

    private static Object nativeApi() {
        if (!isNativeInstalled()) return null;
        try {
            Class<?> apiClass = Class.forName("com.himdsl.api.HimDSLAPI");
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object registration = Bukkit.getServicesManager().getRegistration((Class) apiClass);
            if (registration == null) return null;
            return registration.getClass().getMethod("getProvider").invoke(registration);
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== 统一入口 ====================

    public static class Result {
        public final boolean success;
        public final String message;
        public Result(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    /** 保存脚本（相对脚本根目录） */
    public static Result saveScript(String relativePath, String content) {
        File root = scriptRoot();
        if (root == null || relativePath == null) return new Result(false, "脚本目录不可用");
        return saveScript(new File(root, relativePath), content);
    }

    /**
     * 保存到指定文件（脚本编辑器用，基目录可以是地牢的 code 目录）。
     * 目标位于原生脚本目录内时走原生 API，否则直接写盘。
     */
    public static Result saveScript(File target, String content) {
        if (target == null) return new Result(false, "目标文件为空");

        Object api = nativeApi();
        File root = scriptRoot();
        if (api != null && root != null) {
            try {
                String base = root.getCanonicalPath();
                String path = target.getCanonicalPath();
                if (path.equals(base) || path.startsWith(base + File.separator)) {
                    String rel = path.substring(base.length());
                    if (rel.startsWith(File.separator)) rel = rel.substring(1);
                    Object r = api.getClass().getMethod("saveScript", String.class, String.class)
                            .invoke(api, rel, content);
                    boolean ok = r instanceof Boolean ? (Boolean) r : false;
                    return new Result(ok, ok ? null : "原生 HimDSL 拒绝写入");
                }
            } catch (Throwable t) {
                return new Result(false, "原生 HimDSL 写入失败: " + t.getMessage());
            }
        }

        if (!HimDslEmbedded.isInitialized() && !isNativeInstalled()) {
            return new Result(false, "HimDSL 运行时不可用");
        }
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                return new Result(false, "无法创建目录");
            }
            java.nio.file.Files.write(target.toPath(),
                    (content == null ? "" : content)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new Result(true, null);
        } catch (Exception e) {
            return new Result(false, "写入失败: " + e.getMessage());
        }
    }

    /** 编译检查 */
    public static Result compile(File file) {
        Object api = nativeApi();
        if (api != null) {
            try {
                Object r = api.getClass().getMethod("compile", File.class).invoke(api, file);
                boolean ok = r != null && (Boolean) r.getClass().getMethod("isSuccess").invoke(r);
                String msg = ok ? null : String.valueOf(r.getClass().getMethod("getErrorMessage").invoke(r));
                return new Result(ok, msg);
            } catch (Throwable t) {
                return new Result(false, "原生 HimDSL 编译失败: " + t.getMessage());
            }
        }
        if (!HimDslEmbedded.isInitialized()) {
            return new Result(false, "HimDSL 运行时不可用");
        }
        HimDSLInterpreter.CompileResult r = HimDslEmbedded.compile(file);
        return new Result(r.isSuccess(), r.getErrorMessage());
    }

    /** 供主类在 onEnable 中调用：原生缺席时启动内置运行时 */
    public static void initEmbeddedIfNeeded(HimDungeons plugin) {
        if (isNativeInstalled()) {
            plugin.getLogger().info("[HimDSL] 检测到原生 HimDSL 插件，内置运行时保持休眠（避免冲突）。");
            return;
        }
        HimDslEmbedded.init(plugin);
    }

    /** 供主类在 onDisable 中调用 */
    public static void shutdownEmbedded() {
        HimDslEmbedded.shutdown();
    }
}