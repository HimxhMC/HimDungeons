package com.him.dungeons.provider.item;

import com.him.dungeons.provider.ProviderJson;
import com.him.dungeons.util.DebugUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mimic 聚合适配器（可选）。
 *
 * <p>Mimic 是一个统一的物品/方块抽象层，用一个 {@code Key}
 * （如 {@code itemsadder:ruby_sword}、{@code mmoitems:sword/excalibur}）
 * 同时覆盖 ItemsAdder / MMOItems / Oraxen / Nexo / CraftEngine / MythicMobs /
 * ExecutableItems / EcoItems 等插件，因此我们只写这一个适配器即可“支持”它们。</p>
 *
 * <p>约定与边界：</p>
 * <ul>
 *   <li>Mimic 是独立插件，不是纯库；只在服务器安装了 Mimic 时启用，全部反射访问，
 *       编译期不依赖 Mimic（避免未安装时 {@code NoClassDefFoundError}）；</li>
 *   <li>Mimic 的 Blocks 不包含 Slimefun，Slimefun 仍由
 *       {@link SlimefunItemProvider} 原生处理；</li>
 *   <li>{@code setBlock/getBlockId} 会触碰世界，必须主线程调用；</li>
 *   <li>Mimic 只在“方块为空”时才能 {@code setBlock}，因此恢复前先清空坐标。</li>
 * </ul>
 *
 * @since 6.1
 */
public final class MimicItemProvider implements ItemProvider {

    private static final String PLUGIN_NAME = "Mimic";
    private static final String MIMIC_CLASS = "ru.endlesscode.mimic.Mimic";
    private static final String KEY_CLASS = "net.kyori.adventure.key.Key";

    private Object blocks;
    private Object items;
    private Class<?> keyClass;
    private Method keyOf;
    private Method blocksGetBlockId;
    private Method blocksSetBlock;
    private Method blocksHasBlock;
    private Method itemsGetItemId;
    private boolean resolved;
    private boolean failed;

    @Override public String name() { return "Mimic"; }

    /** 低于原生适配器，便于“装了 Mimic 也优先用原生实现”的场景 */
    @Override public int priority() { return -5; }

    @Override public boolean isAvailable() {
        return Bukkit.getPluginManager().getPlugin(PLUGIN_NAME) != null;
    }

    private synchronized void resolve() {
        if (resolved) return;
        resolved = true;
        Plugin plugin = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        if (plugin == null) return;
        try {
            ClassLoader cl = plugin.getClass().getClassLoader();
            keyClass = Class.forName(KEY_CLASS, true, cl);
            keyOf = keyClass.getMethod("key", String.class);

            Class<?> mimic = Class.forName(MIMIC_CLASS, true, cl);
            Object instance = mimic.getField("INSTANCE").get(null);
            blocks = mimic.getMethod("getBlocks").invoke(instance);
            items = mimic.getMethod("getItems").invoke(instance);
            if (blocks == null || items == null) throw new IllegalStateException("blocks/items 为空");

            blocksGetBlockId = blocks.getClass().getMethod("getBlockId", Block.class);
            blocksHasBlock = blocks.getClass().getMethod("hasBlock", keyClass);
            blocksSetBlock = blocks.getClass().getMethod("setBlock", Block.class, keyClass, String.class);
            itemsGetItemId = items.getClass().getMethod("getItemId", ItemStack.class);
        } catch (Throwable t) {
            failed = true;
            DebugUtil.debug(null, "Mimic 入口解析失败: " + t.getMessage());
        }
    }

    private boolean ready() {
        if (!isAvailable()) return false;
        resolve();
        return !failed && blocks != null && items != null;
    }

    private Object key(String id) {
        if (id == null || id.isEmpty()) return null;
        try {
            return keyOf.invoke(null, id);
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== ItemProvider ====================

    @Override public boolean isCustomItem(ItemStack item) {
        return item != null && idOf(item) != null;
    }

    @Override public String idOf(ItemStack item) {
        if (item == null || !ready()) return null;
        try {
            Object k = itemsGetItemId.invoke(items, item);
            String id = k == null ? null : k.toString();
            // Mimic 把原版物品也归到 minecraft 命名空间，这里只认第三方自定义物品
            return isCustomNamespace(id) ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override public boolean isCustomBlock(Block block) {
        return block != null && blockId(block) != null;
    }

    @Override public boolean hasData(Block block) {
        return blockId(block) != null;
    }

    private String blockId(Block block) {
        if (block == null || !ready()) return null;
        try {
            Object k = blocksGetBlockId.invoke(blocks, block);
            String id = k == null ? null : k.toString();
            // 原版方块同样会被 Mimic 识别为 minecraft:*，不能当作自定义方块保存
            return isCustomNamespace(id) ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isCustomNamespace(String id) {
        return id != null && !id.isEmpty() && !id.startsWith("minecraft:");
    }

    @Override public String readInfo(Block block) {
        return saveBlock(block);
    }

    /**
     * 保存为扁平 JSON：{@code {"id":"itemsadder:xxx","state":"[facing=north]"}}。
     * state 取自原版方块状态（Mimic 的 Blocks 未直接暴露 state）。
     */
    @Override public String saveBlock(Block block) {
        String id = blockId(block);
        if (id == null) return null;
        Map<String, String> data = new LinkedHashMap<>();
        data.put("id", id);
        String state = stateOf(block);
        if (state != null) data.put("state", state);
        return ProviderJson.toJson(data);
    }

    @Override public boolean placeFromJson(Block block, String json) {
        if (block == null || json == null) return false;
        Map<String, String> data = ProviderJson.parse(json.trim());
        if (data == null) return false;
        String id = data.get("id");
        String state = data.get("state");
        return placeBlock(block, id, state);
    }

    @Override public boolean place(Block block, ItemStack item, String json) {
        String id = idOf(item);
        if (id == null) return false;
        return placeBlock(block, id, stateOf(block));
    }

    private boolean placeBlock(Block block, String id, String state) {
        if (block == null || id == null || id.isEmpty() || !ready()) return false;
        Object k = key(id);
        if (k == null) return false;
        try {
            // Mimic 的 setBlock 只接受空方块；原理图已放过底层方块，先清空再交给 Mimic 登记
            if (!block.getType().isAir()) {
                block.setType(Material.AIR, false);
            }
            try {
                Object ok = blocksSetBlock.invoke(blocks, block, k, state);
                if (Boolean.TRUE.equals(ok)) return true;
            } catch (Throwable ignored) {}
            // 状态不合法时退回默认状态
            Object ok = blocksSetBlock.invoke(blocks, block, k, null);
            return Boolean.TRUE.equals(ok);
        } catch (Throwable t) {
            DebugUtil.debug(null, "Mimic 放置失败: " + t.getMessage());
            return false;
        }
    }

    /** 取方块状态的方括号部分，如 {@code [facing=north,half=bottom]} */
    private static String stateOf(Block block) {
        if (block == null) return null;
        try {
            BlockData bd = block.getBlockData();
            String s = bd.getAsString();
            int idx = s.indexOf('[');
            return idx >= 0 ? s.substring(idx) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 供调试/校验：某个 id 是否被 Mimic 识别 */
    public boolean hasBlockId(String id) {
        if (id == null || !ready()) return false;
        Object k = key(id);
        if (k == null) return false;
        try {
            return Boolean.TRUE.equals(blocksHasBlock.invoke(blocks, k));
        } catch (Throwable t) {
            return false;
        }
    }

    @Override public void shutdown() {
        blocks = null;
        items = null;
        keyClass = null;
        keyOf = null;
        blocksGetBlockId = null;
        blocksSetBlock = null;
        blocksHasBlock = null;
        itemsGetItemId = null;
        resolved = false;
        failed = false;
    }
}
