package com.him.dungeons.provider.item;

import com.him.dungeons.provider.Provider;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

/**
 * 物品 / 方块适配器正式契约（Slimefun / ItemsAdder / Oraxen 等）。
 *
 * <p>该接口是 HimDungeons 与“第三方自定义物品插件”之间的稳定扩展点。
 * 所有方法都允许返回最保守的结果（{@code false}/{@code null}），
 * 由 {@link com.him.dungeons.provider.ProviderRegistry} 负责在所有已注册适配器间
 * 选择能处理目标方块的那个。这样新增插件时无需改动核心逻辑，保持弹性。</p>
 *
 * <p>实现方约定：</p>
 * <ul>
 *   <li>{@link #name()} 同时作为配置文件里的键（除非重写 {@link #configKey()}）；</li>
 *   <li>{@link #saveBlock(Block)} 与 {@link #loadBlock(Block, String)} 必须成对，
 *       前者产出的字符串必须是后者认识的格式；</li>
 *   <li>所有反射调用请自行捕获异常，返回安全值，不要向调用方抛异常。</li>
 * </ul>
 *
 * @since 6.1
 */
public interface ItemProvider extends Provider {

    /** 多个适配器都能处理时，优先级高者优先（默认 0） */
    default int priority() {
        return 0;
    }

    /** 该物品是否由本插件管理 */
    boolean isCustomItem(ItemStack item);

    /** 物品的唯一标识（用于配置匹配），非本插件物品返回 null */
    String idOf(ItemStack item);

    /** 该方块是否由本插件管理（默认按方块材质构造物品判断） */
    default boolean isCustomBlock(Block block) {
        if (block == null) return false;
        try {
            return isCustomItem(new ItemStack(block.getType()));
        } catch (Exception e) {
            return false;
        }
    }

    /** 该方块是否带有本插件的可保存数据（默认以 {@link #readInfo(Block)} 判断） */
    default boolean hasData(Block block) {
        try {
            return readInfo(block) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /** 用本插件 API 放置方块（保留自定义数据）；默认不支持 */
    default boolean place(Block block, ItemStack item, String json) {
        return false;
    }

    /** 读取方块的插件数据（JSON）；默认不支持 */
    default String readInfo(Block block) {
        return null;
    }

    /** 该适配器在房间/装饰 yml 里使用的配置键（默认取适配器名小写） */
    default String configKey() {
        return name() == null ? "" : name().toLowerCase();
    }

    /** 配置键是否属于本适配器（默认按 {@link #configKey()} 忽略大小写比较） */
    default boolean supportsKey(String key) {
        return key != null && key.equalsIgnoreCase(configKey());
    }

    /** 从配置里的 JSON 放置方块；默认不支持 */
    default boolean placeFromJson(Block block, String json) {
        return false;
    }

    /**
     * 保存：把方块上的插件数据序列化成字符串。
     * 具体格式（JSON / Base64 序列化 / 普通字符串）由实现自行决定。
     * 返回 null 表示该方块没有插件数据。
     */
    default String saveBlock(Block block) {
        return readInfo(block);
    }

    /** 加载：用 {@link #saveBlock(Block)} 产出的字符串恢复方块 */
    default boolean loadBlock(Block block, String data) {
        return placeFromJson(block, data);
    }

    /**
     * 处理原版方块实体里嵌套的插件物品（例如箱子里的 Slimefun 物品）。
     * 保存原版 NBT 前调用，实现可修改/移除其中的插件物品。
     */
    default void sanitizeBlockEntity(Block block, java.util.Map<String, Object> nbt) {
    }
}
