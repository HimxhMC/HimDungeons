package com.him.dungeons.himdsl;

import com.him.dungeons.himdsl.HimDslEmbedded;

import com.him.dungeons.HimDungeons;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;

/**
 * 原生 HimDSL 插件守卫。
 *
 * <p>如果服务器在 HimDungeons 之后才加载原生 HimDSL（此时内置运行时可能已经启动），
 * 这里会立刻关闭内置运行时，保证任何时刻最多只有一套 HimDSL 引擎在跑脚本。</p>
 */
public final class HimDslNativeGuard implements Listener {

    private final HimDungeons plugin;

    public HimDslNativeGuard(HimDungeons plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(PluginEnableEvent event) {
        if (!"HimDSL".equalsIgnoreCase(event.getPlugin().getName())) return;
        if (!HimDslEmbedded.isInitialized()) return;

        HimDslEmbedded.shutdown();
        plugin.getLogger().warning("[HimDSL] 原生 HimDSL 插件已加载，内置运行时已关闭以避免冲突。"
                + "脚本读写将自动切换到原生插件。");
    }
}