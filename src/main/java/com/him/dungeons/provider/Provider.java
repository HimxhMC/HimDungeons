package com.him.dungeons.provider;

import org.bukkit.plugin.Plugin;

/**
 * 第三方插件适配器基类。
 *
 * <p>所有软依赖适配都实现该接口，由 {@link ProviderRegistry} 统一注册与查询。
 * 适配器内部一律使用反射，避免在编译期依赖第三方插件。</p>
 */
public interface Provider {

    /** 适配器名称（同时作为配置键） */
    String name();

    /** 第三方插件是否已安装并启用 */
    boolean isAvailable();

    /** 插件启用时调用 */
    default void init(Plugin plugin) {}

    /** 插件卸载时调用 */
    default void shutdown() {}
}