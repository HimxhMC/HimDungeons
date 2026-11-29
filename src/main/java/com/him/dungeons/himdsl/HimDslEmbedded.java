package com.him.dungeons.himdsl;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.himdsl.runtime.EventListener;
import com.him.dungeons.himdsl.runtime.Security;
import com.him.dungeons.himdsl.runtime.SecurityConfig;
import com.him.dungeons.himdsl.runtime.SecurityLevel;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.logging.Logger;

/**
 * HimDSL 内置运行时（嵌入版）。
 *
 * <p>与独立 HimDSL 插件的关系：两者代码同源，但本类所在的包被整体重定位为
 * {@code com.him.dungeons.himdsl}，ANTLR 运行时被重定位为
 * {@code com.him.dungeons.libs.antlr}，因此即使服务器同时装了原生 HimDSL 插件，
 * 也不会出现类冲突。是否启用由 {@link HimDslBridge} 决定：原生插件存在时
 * 内置版本完全不初始化，避免重复注册监听器 / 命令 / 调度任务。</p>
 *
 * <p>数据目录固定为 {@code plugins/HimDungeons/himdsl/}，与原生插件的
 * {@code plugins/HimDSL/} 完全隔离。</p>
 */
public final class HimDslEmbedded {

    /** 调试日志开关（对应原生插件的 /himdsl debug on） */
    public static boolean DEBUG_MODE = false;
    /** 打印脚本源码开关 */
    public static boolean CODE_MODE = false;

    private static volatile Plugin owner;
    private static volatile File workingDirectory;
    private static volatile HimDSLInterpreter interpreter;
    private static volatile EventListener eventListener;
    private static volatile boolean initialized;

    private HimDslEmbedded() {}

    // ==================== 生命周期 ====================

    public static synchronized void init(HimDungeons plugin) {
        if (initialized) return;
        if (plugin == null) return;

        owner = plugin;
        File dir = new File(plugin.getDataFolder(), "himdsl");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("[HimDSL] 无法创建脚本目录: " + dir.getPath());
        }
        workingDirectory = dir;

        // 安全配置必须在解释器之前加载
        SecurityConfig securityConfig = new SecurityConfig();
        securityConfig.load(new File(dir, "config.yml"));
        securityConfig.harden();          // 内置模式强制加固（硬黑名单 + 关闭审计放行）
        Security.init(securityConfig);
        ScriptLevelStore.get().reload();

        interpreter = new HimDSLInterpreter(dir);
        eventListener = interpreter.getRuntime().eventListener;
        Bukkit.getPluginManager().registerEvents(eventListener, plugin);
        // GUI 监听器延迟到脚本真正用到时再注册（runtime.ensureGuiListener）
        initialized = true;

        Logger log = plugin.getLogger();
        log.info("[HimDSL] 内置运行时已启用，脚本目录: " + dir.getPath()
                + "，安全级别: " + securityConfig.getDefaultLevel().name().toLowerCase()
                + (securityConfig.isAuditOnly() ? "（审计模式）" : ""));
    }

    public static synchronized void shutdown() {
        if (!initialized) return;
        initialized = false;
        try {
            if (interpreter != null && interpreter.getRuntime() != null) {
                interpreter.getRuntime().resources.clearAll();
            }
        } catch (Throwable ignored) {
        }
        interpreter = null;
        eventListener = null;
        workingDirectory = null;
        owner = null;
        ASYNC_POOL.shutdownNow();
    }

    // ==================== 状态 ====================

    public static boolean isInitialized() { return initialized; }

    /** 宿主插件实例（内置模式下即 HimDungeons） */
    public static Plugin plugin() { return owner; }

    /** 脚本根目录 */
    public static File workingDirectory() { return workingDirectory; }

    public static HimDSLInterpreter interpreter() { return interpreter; }

    /** 后台单线程：异步脚本串行执行，避免并发进入解释器 */
    private static final java.util.concurrent.ExecutorService ASYNC_POOL =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "HimDSL-Async");
                t.setDaemon(true);
                return t;
            });

    /** 在后台线程执行脚本（一次一个，不阻塞主线程） */
    public static void runAsync(File file) {
        if (!initialized || file == null) return;
        ASYNC_POOL.submit(() -> {
            HimDSLInterpreter.ExecutionResult r = run(file);
            if (owner != null) {
                org.bukkit.Bukkit.getScheduler().runTask(owner, () -> {
                    if (r.isSuccess()) {
                        info("异步脚本完成: " + file.getName());
                    } else {
                        info("异步脚本失败: " + file.getName()
                                + " - " + HimDslMessages.localize(r.getErrorMessage()));
                    }
                });
            }
        });
    }

    /** 调试日志（仅 DEBUG_MODE），自动 i18n */
    public static void debug(String msg) {
        if (DEBUG_MODE) org.bukkit.Bukkit.getLogger().info("[HimDSL] " + HimDslMessages.localize(msg));
    }

    /** 常规日志（总是输出），自动 i18n */
    public static void info(String msg) {
        org.bukkit.Bukkit.getLogger().info("[HimDSL] " + HimDslMessages.localize(msg));
    }

    /** 兼容原 Bukkit.getLogger().info(...) 调用：统一加前缀并做 i18n */
    public static void log(String msg) {
        org.bukkit.Bukkit.getLogger().info("[HimDSL] " + HimDslMessages.localize(msg));
    }

    /**
     * 解析脚本安全层级：GUI 里右键设置的显式层级优先，其次配置文件 per-script，最后默认。
     */
    public static SecurityLevel resolveLevel(File scriptFile, String scriptId, SecurityConfig cfg) {
        SecurityLevel explicit = ScriptLevelStore.get().levelFor(scriptFile);
        if (explicit != null) return explicit;
        return cfg != null ? cfg.levelFor(scriptId) : SecurityLevel.NORMAL;
    }

    // ==================== 执行 ====================

    /** 解析相对路径为脚本文件；越界返回 null */
    public static File resolve(String relativePath) {
        File base = workingDirectory;
        if (base == null || relativePath == null || relativePath.isEmpty()) return null;
        File target = new File(base, relativePath).getAbsoluteFile();
        try {
            String basePath = base.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            if (!targetPath.equals(basePath) && !targetPath.startsWith(basePath + File.separator)) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
        return target;
    }

    public static HimDSLInterpreter.CompileResult compile(File file) {
        HimDSLInterpreter it = interpreter;
        if (it == null || file == null) {
            return new HimDSLInterpreter.CompileResult(false, "内置 HimDSL 运行时未启用");
        }
        return it.compile(file);
    }

    public static HimDSLInterpreter.ExecutionResult run(File file, String... args) {
        HimDSLInterpreter it = interpreter;
        if (it == null || file == null) {
            return new HimDSLInterpreter.ExecutionResult(false, "内置 HimDSL 运行时未启用");
        }
        return it.run(file, args);
    }

    /** 写入脚本（相对路径），自动创建父目录 */
    public static boolean saveScript(String relativePath, String content) {
        File target = resolve(relativePath);
        if (target == null) return false;
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) return false;
            java.nio.file.Files.write(target.toPath(),
                    (content == null ? "" : content).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return true;
        } catch (Exception e) {
            if (owner != null) {
                owner.getLogger().warning("[HimDSL] 保存脚本失败: " + relativePath + " - " + e.getMessage());
            }
            return false;
        }
    }
}