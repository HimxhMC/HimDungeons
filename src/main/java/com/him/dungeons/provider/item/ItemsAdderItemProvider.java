package com.him.dungeons.provider.item;

import com.him.dungeons.provider.ProviderJson;
import com.him.dungeons.util.DebugUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ItemsAdder 原生适配器（可选，Mimic 不存在时启用）。
 *
 * <p>为什么不总是用 Mimic：有些用户不想额外安装 Mimic。此适配器直接用
 * ItemsAdder 自己的 API 保存/放置自定义方块，保证 ItemsAdder 的
 * region 数据被正确登记（单纯 {@code setType} 只会得到“看起来像但不可用”的假方块）。</p>
 *
 * <p>全部反射，编译期不依赖 ItemsAdder。若同时安装了 Mimic，则由
 * {@link MimicItemProvider} 统一处理，本适配器不启用，避免重复登记同一方块。</p>
 *
 * <p>注意：{@code CustomBlock#place} 需要主线程；原理图粘贴的方块实体阶段已在主线程执行。</p>
 *
 * @since 6.1
 */
public final class ItemsAdderItemProvider implements ItemProvider {

    private static final String PLUGIN_NAME = "ItemsAdder";
    private static final String MIMIC_NAME = "Mimic";
    private static final String CUSTOM_BLOCK = "dev.lone.itemsadder.api.CustomBlock";
    private static final String CUSTOM_STACK = "dev.lone.itemsadder.api.CustomStack";

    private Method blockByAlreadyPlaced;
    private Method blockGetNamespacedId;
    private Method blockPlace2;
    private Method blockPlace3;
    private Method stackByItemStack;
    private Method stackGetNamespacedId;
    private boolean resolved;
    private boolean failed;

    @Override public String name() { return "ItemsAdder"; }

    /** 高于 Mimic，作为 IA 的原生实现；Mimic 存在时本适配器直接不启用 */
    @Override public int priority() { return 10; }

    @Override public boolean isAvailable() {
        return Bukkit.getPluginManager().getPlugin(PLUGIN_NAME) != null
                && Bukkit.getPluginManager().getPlugin(MIMIC_NAME) == null;
    }

    private synchronized void resolve() {
        if (resolved) return;
        resolved = true;
        Plugin plugin = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        if (plugin == null) return;
        try {
            ClassLoader cl = plugin.getClass().getClassLoader();
            Class<?> cb = Class.forName(CUSTOM_BLOCK, true, cl);
            blockByAlreadyPlaced = cb.getMethod("byAlreadyPlaced", Block.class);
            blockGetNamespacedId = cb.getMethod("getNamespacedID");
            try {
                blockPlace2 = cb.getMethod("place", String.class, Location.class);
            } catch (NoSuchMethodException ignored) {}
            try {
                blockPlace3 = cb.getMethod("place", String.class, Location.class, boolean.class);
            } catch (NoSuchMethodException ignored) {}
            if (blockPlace2 == null && blockPlace3 == null) {
                throw new IllegalStateException("找不到 CustomBlock#place");
            }

            Class<?> cs = Class.forName(CUSTOM_STACK, true, cl);
            stackByItemStack = cs.getMethod("byItemStack", ItemStack.class);
            stackGetNamespacedId = cs.getMethod("getNamespacedID");
        } catch (Throwable t) {
            failed = true;
            DebugUtil.debug(null, "ItemsAdder 入口解析失败: " + t.getMessage());
        }
    }

    private boolean ready() {
        if (!isAvailable()) return false;
        resolve();
        return !failed && blockByAlreadyPlaced != null;
    }

    // ==================== ItemProvider ====================

    @Override public boolean isCustomItem(ItemStack item) {
        return item != null && idOf(item) != null;
    }

    @Override public String idOf(ItemStack item) {
        if (item == null || !ready()) return null;
        try {
            Object stack = stackByItemStack.invoke(null, item);
            if (stack == null) return null;
            Object id = stackGetNamespacedId.invoke(stack);
            return id == null ? null : String.valueOf(id);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override public boolean isCustomBlock(Block block) {
        return block != null && placedId(block) != null;
    }

    @Override public boolean hasData(Block block) {
        return placedId(block) != null;
    }

    private String placedId(Block block) {
        if (block == null || !ready()) return null;
        try {
            Object cb = blockByAlreadyPlaced.invoke(null, block);
            if (cb == null) return null;
            Object id = blockGetNamespacedId.invoke(cb);
            return id == null ? null : String.valueOf(id);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override public String readInfo(Block block) {
        return saveBlock(block);
    }

    /** 扁平 JSON：{@code {"id":"namespace:block","state":"minecraft:note_block[...]"}} */
    @Override public String saveBlock(Block block) {
        String id = placedId(block);
        if (id == null) return null;
        Map<String, String> data = new LinkedHashMap<>();
        data.put("id", id);
        String state = fullState(block);
        if (state != null) data.put("state", state);
        return ProviderJson.toJson(data);
    }

    @Override public boolean placeFromJson(Block block, String json) {
        if (block == null || json == null) return false;
        Map<String, String> data = ProviderJson.parse(json.trim());
        if (data == null) return false;
        return placeBlock(block, data.get("id"), data.get("state"));
    }

    @Override public boolean place(Block block, ItemStack item, String json) {
        String id = idOf(item);
        if (id == null) return false;
        return placeBlock(block, id, fullState(block));
    }

    private boolean placeBlock(Block block, String id, String state) {
        if (block == null || id == null || id.isEmpty() || !ready()) return false;
        try {
            // IA 的 place 只接受空坐标；先清空底层方块，再由 IA 完整登记自定义方块
            if (!block.getType().isAir()) {
                block.setType(Material.AIR, false);
            }
            Object result = null;
            if (blockPlace2 != null) {
                result = blockPlace2.invoke(null, id, block.getLocation());
            }
            if (result == null && blockPlace3 != null) {
                result = blockPlace3.invoke(null, id, block.getLocation(), true);
            }
            if (result == null) return false;
            // IA 默认状态可能与房间朝向不同，回写保存的原版方块状态
            if (state != null && !state.isEmpty()) {
                try {
                    BlockData bd = Bukkit.createBlockData(state);
                    block.setBlockData(bd, false);
                } catch (Throwable ignored) {}
            }
            return true;
        } catch (Throwable t) {
            DebugUtil.debug(null, "ItemsAdder 放置失败: " + t.getMessage());
            return false;
        }
    }

    private static String fullState(Block block) {
        if (block == null) return null;
        try {
            return block.getBlockData().getAsString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override public void shutdown() {
        blockByAlreadyPlaced = null;
        blockGetNamespacedId = null;
        blockPlace2 = null;
        blockPlace3 = null;
        stackByItemStack = null;
        stackGetNamespacedId = null;
        resolved = false;
        failed = false;
    }
}
