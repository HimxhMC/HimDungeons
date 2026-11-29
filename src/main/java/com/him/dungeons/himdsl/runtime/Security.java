package com.him.dungeons.himdsl.runtime;

import org.bukkit.Bukkit;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class Security {

    private static final ThreadLocal<SecurityContext> CTX = new ThreadLocal<>();
    private static volatile SecurityConfig config;
    private static final Set<String> warnedKeys = ConcurrentHashMap.newKeySet();

    private Security() {}

    public static void init(SecurityConfig c) { config = c; warnedKeys.clear(); }
    public static SecurityConfig getConfig() { return config; }

    public static void set(SecurityContext ctx) {
        if (ctx == null) CTX.remove(); else CTX.set(ctx);
    }
    public static SecurityContext currentContext() { return CTX.get(); }
    public static void clear() { CTX.remove(); }
    public static void clearWarnings() { warnedKeys.clear(); }

    /** 能力检查 */
    public static void check(Capability cap) {
        SecurityContext ctx = CTX.get();
        SecurityConfig cfg = config;
        if (ctx == null || cfg == null) return;
        if (cfg.isAllowed(ctx.level, cap)) return;

        if (cfg.isAuditOnly()) {
            warnOnce("audit", ctx, "能力 " + cap, "检测到使用（审计放行）");
            return;
        }
        warnOnce("denied", ctx, "能力 " + cap, "被拒绝");
        throw new PermissionDeniedException(cap,
                com.him.dungeons.himdsl.HimDslMessages.get("security.capability-denied",
                        "脚本 %script% 无权使用能力 %cap%")
                        .replace("%script%", ctx.scriptId).replace("%cap%", String.valueOf(cap)));
    }

    /** 类黑名单检查；trusted 绕过（但 {@link HardDeny} 永不绕过） */
    public static void checkClass(String className) {
        // 硬拦截：不受 trusted / audit-only / 用户配置影响
        if (HardDeny.isForbiddenClass(className)) {
            throw new PermissionDeniedException(Capability.CLASS_LOAD,
                    com.him.dungeons.himdsl.HimDslMessages.get("security.hard-class",
                            "脚本 %script% 被硬策略禁止访问类 %class%")
                            .replace("%script%", scriptId()).replace("%class%", className));
        }
        SecurityContext ctx = CTX.get();
        SecurityConfig cfg = config;
        if (ctx == null || cfg == null) return;
        if (ctx.level == SecurityLevel.TRUSTED) return;
        if (!cfg.isClassBlacklisted(className)) return;

        if (cfg.isAuditOnly()) {
            warnOnce("audit", ctx, "类 " + className, "黑名单命中（审计放行）");
            return;
        }
        warnOnce("denied", ctx, "类 " + className, "黑名单命中");
        throw new PermissionDeniedException(Capability.CLASS_LOAD,
                com.him.dungeons.himdsl.HimDslMessages.get("security.class-denied",
                        "脚本 %script% 不允许访问类 %class%")
                        .replace("%script%", ctx.scriptId).replace("%class%", className));
    }

    /** 方法名黑名单检查；trusted 绕过（但 {@link HardDeny} 永不绕过） */
    public static void checkMethod(String methodName) {
        // 硬拦截：不受 trusted / audit-only / 用户配置影响
        if (HardDeny.isForbiddenMethod(methodName)) {
            throw new PermissionDeniedException(Capability.CLASS_LOAD,
                    com.him.dungeons.himdsl.HimDslMessages.get("security.hard-method",
                            "脚本 %script% 被硬策略禁止调用方法 %method%")
                            .replace("%script%", scriptId()).replace("%method%", methodName));
        }
        SecurityContext ctx = CTX.get();
        SecurityConfig cfg = config;
        if (ctx == null || cfg == null) return;
        if (ctx.level == SecurityLevel.TRUSTED) return;
        if (!cfg.isMethodBlacklisted(methodName)) return;

        if (cfg.isAuditOnly()) {
            warnOnce("audit", ctx, "方法 " + methodName, "黑名单命中（审计放行）");
            return;
        }
        warnOnce("denied", ctx, "方法 " + methodName, "黑名单命中");
        throw new PermissionDeniedException(Capability.CLASS_LOAD,
                com.him.dungeons.himdsl.HimDslMessages.get("security.method-denied",
                        "脚本 %script% 不允许调用方法 %method%")
                        .replace("%script%", ctx.scriptId).replace("%method%", methodName));
    }

    private static String scriptId() {
        SecurityContext ctx = CTX.get();
        return ctx == null ? "-" : ctx.scriptId;
    }

    /** 当前脚本 ID（供结构体实例归属 / 析构使用） */
    public static String currentScriptId() {
        return scriptId();
    }

    /** 当前安全上下文 */
    public static SecurityContext current() {
        return CTX.get();
    }

    /** 当前安全上下文（嵌套执行时用于保存/恢复） */

    private static void warnOnce(String kind, SecurityContext ctx, String item, String msg) {
        String key = kind + ":" + ctx.scriptId + ":" + item;
        if (!warnedKeys.add(key)) return;
        Bukkit.getLogger().warning("[HimDSL] [安全] " + msg + " → " + ctx.scriptId + " / " + item);
    }
}
