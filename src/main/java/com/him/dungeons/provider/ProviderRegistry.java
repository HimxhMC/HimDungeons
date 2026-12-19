package com.him.dungeons.provider;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.provider.item.ItemProvider;
import com.him.dungeons.provider.item.ItemsAdderItemProvider;
import com.him.dungeons.provider.item.MimicItemProvider;
import com.him.dungeons.provider.item.SlimefunItemProvider;
import com.him.dungeons.provider.mob.MythicMobsProvider;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 适配器注册表。
 *
 * <p>启动时注册所有内置适配器；外部插件可通过 {@link #register(Provider)} 追加。
 * 通过 {@link #get(Class)} 或 {@link #getByName(String)} 获取实例。</p>
 *
 * <p>物品/方块相关操作统一走这里，按 {@link ItemProvider#priority()} 从高到低
 * 尝试，单个适配器抛异常不会影响其他适配器。</p>
 */
public final class ProviderRegistry {

    private static final Map<String, Provider> PROVIDERS = new LinkedHashMap<>();
    private static boolean initialized;

    private ProviderRegistry() {}

    public static synchronized void init(HimDungeons plugin) {
        if (initialized) return;
        initialized = true;
        register(new MythicMobsProvider());
        register(new SlimefunItemProvider());
        // ItemsAdder 原生实现（仅在未装 Mimic 时启用）；Mimic 作为聚合层覆盖更多插件
        register(new ItemsAdderItemProvider());
        register(new MimicItemProvider());
        for (Provider p : PROVIDERS.values()) {
            try { p.init(plugin); } catch (Throwable t) { plugin.getLogger().warning("[Provider] " + p.name() + " 初始化失败: " + t.getMessage()); }
        }
        plugin.getLogger().info("[Provider] 已注册适配器: " + PROVIDERS.keySet());
    }

    public static synchronized void register(Provider provider) {
        if (provider == null || provider.name() == null) return;
        PROVIDERS.put(provider.name().toLowerCase(), provider);
    }

    /** 注册物品适配器（语法糖，供外部插件调用） */
    public static void registerItem(ItemProvider provider) {
        register(provider);
    }

    @SuppressWarnings("unchecked")
    public static <T extends Provider> T get(Class<T> type) {
        for (Provider p : PROVIDERS.values()) {
            if (type.isInstance(p)) return (T) p;
        }
        return null;
    }

    public static Provider getByName(String name) {
        return name == null ? null : PROVIDERS.get(name.toLowerCase());
    }

    public static synchronized void shutdown() {
        for (Provider p : PROVIDERS.values()) {
            try { p.shutdown(); } catch (Throwable ignored) {}
        }
    }

    /** 按优先级从高到低排序后的所有适配器快照 */
    private static List<Provider> sortedProviders() {
        List<Provider> list = new ArrayList<>(PROVIDERS.values());
        list.sort((a, b) -> Integer.compare(priorityOf(b), priorityOf(a)));
        return list;
    }

    private static int priorityOf(Provider p) {
        return p instanceof ItemProvider ip ? ip.priority() : 0;
    }

    /** 优先级最高的物品类适配器 */
    public static ItemProvider itemProvider() {
        List<ItemProvider> all = itemProviders();
        return all.isEmpty() ? null : all.get(0);
    }

    /** 所有物品适配器（按优先级从高到低，只读快照） */
    public static List<ItemProvider> itemProviders() {
        List<ItemProvider> out = new ArrayList<>();
        for (Provider p : sortedProviders()) {
            if (p instanceof ItemProvider ip) out.add(ip);
        }
        return out;
    }

    /** 找到配置键对应的物品适配器 */
    public static ItemProvider providerForKey(String key) {
        if (key == null) return null;
        for (ItemProvider ip : itemProviders()) {
            if (ip.supportsKey(key)) return ip;
        }
        return null;
    }

    /** 该方块是否由任一已启用适配器管理 */
    public static boolean isCustomBlock(Block block) {
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip)) continue;
            try {
                if (ip.isCustomBlock(block)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /** 读取方块插件数据（返回 {key, data}），无则 null */
    public static Map<String, String> readBlock(Block block) {
        return saveBlock(block);
    }

    /** 用第一个能处理该方块的适配器放置；成功返回 true */
    public static boolean placeAny(Block block, ItemStack item, String json) {
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip)) continue;
            try {
                if (ip.place(block, item, json)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /** 用第一个能处理该数据的适配器按数据字符串恢复方块；成功返回 true */
    public static boolean placeFromData(Block block, String data) {
        if (block == null || data == null) return false;
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip)) continue;
            try {
                if (ip.placeFromJson(block, data)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /** 保存：返回第一个能处理该方块的适配器的 {key, data} */
    public static Map<String, String> saveBlock(Block block) {
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip)) continue;
            try {
                String data = ip.saveBlock(block);
                if (data != null) {
                    Map<String, String> m = new LinkedHashMap<>();
                    m.put("key", ip.configKey());
                    m.put("data", data);
                    return m;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** 加载：按 key 找适配器并恢复 */
    public static boolean loadBlock(String key, Block block, String data) {
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip) || !ip.supportsKey(key)) continue;
            try {
                return ip.loadBlock(block, data);
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    /** 保存原版方块实体前，让各适配器清理嵌套的插件物品 */
    public static void sanitizeBlockEntity(Block block, Map<String, Object> nbt) {
        for (ItemProvider ip : itemProviders()) {
            if (!safeAvailable(ip)) continue;
            try { ip.sanitizeBlockEntity(block, nbt); } catch (Throwable ignored) {}
        }
    }

    private static boolean safeAvailable(ItemProvider ip) {
        try {
            return ip.isAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    /** MythicMobs 适配器 */
    public static MythicMobsProvider mythicMobs() {
        return get(MythicMobsProvider.class);
    }

    public static void init(Plugin plugin) {
        // 兼容外部调用
    }
}
