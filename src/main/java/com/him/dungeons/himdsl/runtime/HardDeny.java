package com.him.dungeons.himdsl.runtime;

import java.util.List;
import java.util.Set;

/**
 * 内置 HimDSL 的强制黑名单（硬拦截）。
 *
 * <p>与 {@link SecurityConfig} 里可配置的黑名单不同：这里的条目<b>不受</b>
 * {@code trusted} 级别、{@code audit-only} 或用户配置文件影响，任何脚本、
 * 任何层级都无法使用。原生 HimDSL 插件不受此限制（它有自己的配置）。</p>
 *
 * <p>拦截目标：进程执行、JVM 控制、反射逃逸、类加载器、网络、序列化 gadget。</p>
 */
public final class HardDeny {

    private HardDeny() {}

    /** 精确类名 */
    public static final Set<String> CLASSES = Set.of(
            // 进程 / 命令执行
            "java.lang.Runtime",
            "java.lang.ProcessBuilder",
            "java.lang.Process",
            "java.lang.ProcessHandle",
            "java.lang.ProcessHandleImpl",
            // JVM 控制
            "java.lang.System",
            "java.lang.Thread",
            "java.lang.ClassLoader",
            "java.lang.Module",
            "java.lang.ModuleLayer",
            // 反射 / 方法句柄
            "java.lang.reflect.AccessibleObject",
            "java.lang.reflect.Field",
            "java.lang.reflect.Method",
            "java.lang.reflect.Constructor",
            "java.lang.invoke.MethodHandle",
            "java.lang.invoke.MethodHandles",
            "java.lang.invoke.VarHandle",
            "sun.misc.Unsafe",
            "jdk.internal.misc.Unsafe",
            // 类加载 / 脚本引擎
            "java.net.URLClassLoader",
            "java.util.ServiceLoader",
            "javax.script.ScriptEngineManager",
            "jdk.nashorn.api.scripting.NashornScriptEngineFactory",
            // 反序列化 gadget 入口
            "java.rmi.server.UnicastRemoteObject",
            "org.apache.commons.collections.functors.InvokerTransformer",
            "org.apache.commons.collections4.functors.InvokerTransformer"
    );

    /** 类名前缀 */
    public static final List<String> PREFIXES = List.of(
            "sun.",
            "com.sun.",
            "jdk.internal.",
            "jdk.nashorn.",
            "java.lang.reflect.",
            "java.lang.invoke.",
            "java.net.",
            "javax.",
            "java.rmi."
    );

    /** 方法名（任意对象上出现即拒绝） */
    public static final Set<String> METHODS = Set.of(
            // 进程 / JVM
            "exec", "exit", "halt", "getRuntime", "setSecurityManager",
            // 反射逃逸
            "getClass", "forName", "loadClass", "defineClass",
            "getMethod", "getDeclaredMethod", "getMethods", "getDeclaredMethods",
            "getField", "getDeclaredField", "getFields", "getDeclaredFields",
            "getConstructor", "getDeclaredConstructor",
            "getConstructors", "getDeclaredConstructors",
            "setAccessible", "invoke", "newInstance",
            // 类加载
            "getSystemClassLoader", "getParent", "getResource", "getResourceAsStream"
    );

    public static boolean isForbiddenClass(String className) {
        if (className == null || className.isEmpty()) return false;
        if (CLASSES.contains(className)) return true;
        for (String p : PREFIXES) {
            if (className.startsWith(p)) return true;
        }
        return false;
    }

    public static boolean isForbiddenMethod(String methodName) {
        return methodName != null && METHODS.contains(methodName);
    }

    /** 供日志/审计使用 */
    public static String describe() {
        return "classes=" + CLASSES.size() + ", prefixes=" + PREFIXES.size()
                + ", methods=" + METHODS.size();
    }
}