package com.him.dungeons.api;

import com.him.dungeons.provider.ProviderRegistry;
import com.him.dungeons.provider.item.ItemProvider;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 物品 / 方块适配器对外正式 API。
 *
 * <p>第三方插件可实现 {@link ItemProvider} 并调用 {@link #register(ItemProvider)}
 * 接入 HimDungeons 的“保存 / 还原插件方块”流程；也可通过本类查询、放置、
 * 保存任意已注册适配器的方块数据。</p>
 *
 * <p>HimDungeons 自身也只通过该门面（或 {@link ProviderRegistry}）访问适配器，
 * 保证接口稳定。所有方法都做了异常兜底，不会因单个适配器出错而中断整体流程。</p>
 *
 * @since 6.1
 */
public final class ItemProviderAPI {

    private ItemProviderAPI() {}

    /** 注册一个物品适配器（同名会覆盖旧实例） */
    public static void register(ItemProvider provider) {
        ProviderRegistry.registerItem(provider);
    }

    /** 所有已注册的物品适配器（按优先级从高到低，只读） */
    public static List<ItemProvider> providers() {
        return Collections.unmodifiableList(ProviderRegistry.itemProviders());
    }

    /** 按配置键查找适配器（如 "slimefun"） */
    public static ItemProvider forKey(String key) {
        return ProviderRegistry.providerForKey(key);
    }

    /** 该方块是否由任一已启用适配器管理 */
    public static boolean isCustomBlock(Block block) {
        return ProviderRegistry.isCustomBlock(block);
    }

    /** 尝试用任一适配器放置方块（保留插件数据）；成功返回 true */
    public static boolean place(Block block, ItemStack item, String data) {
        return ProviderRegistry.placeAny(block, item, data);
    }

    /** 用任一适配器按已保存的数据字符串恢复方块；成功返回 true */
    public static boolean placeData(Block block, String data) {
        return ProviderRegistry.placeFromData(block, data);
    }

    /**
     * 保存方块上的插件数据。
     *
     * @return {@code key} = 适配器配置键、{@code data} = 序列化数据；无插件数据返回 null
     */
    public static Map<String, String> save(Block block) {
        Map<String, String> m = ProviderRegistry.saveBlock(block);
        return m == null ? null : Collections.unmodifiableMap(m);
    }

    /** 按配置键还原方块数据 */
    public static boolean load(String key, Block block, String data) {
        return ProviderRegistry.loadBlock(key, block, data);
    }

    /** 保存原版方块实体前清理其中的插件物品 */
    public static void sanitizeBlockEntity(Block block, Map<String, Object> nbt) {
        ProviderRegistry.sanitizeBlockEntity(block, nbt);
    }
}
