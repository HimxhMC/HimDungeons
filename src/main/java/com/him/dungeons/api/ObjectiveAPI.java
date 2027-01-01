package com.him.dungeons.api;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.service.ObjectiveService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * 目标系统对外接口。
 *
 * <p>供其他插件 / 脚本主动上报条件完成情况：</p>
 * <ul>
 *   <li>{@link #notifyInventory(Player, ItemStack)} 背包物品</li>
 *   <li>{@link #notifyBlockState(String, Material, Material)} 方块状态变化</li>
 * </ul>
 */
public final class ObjectiveAPI {

    private ObjectiveAPI() {}

    private static ObjectiveService service() {
        HimDungeons p = HimDungeons.getInstance();
        return p == null ? null : p.getObjectiveService();
    }

    /** 上报：玩家背包出现某物品 */
    public static boolean notifyInventory(Player player, ItemStack item) {
        ObjectiveService s = service();
        if (s == null) return false;
        s.notifyInventory(player, item);
        return true;
    }

    /** 上报：某世界内方块由 from 变为 to（完整 BlockData，可区分 NBT 状态） */
    public static boolean notifyBlockState(String world, org.bukkit.block.data.BlockData from,
                                          org.bukkit.block.data.BlockData to) {
        ObjectiveService s = service();
        if (s == null) return false;
        s.notifyBlockState(world, from.getAsString(), to.getAsString());
        return true;
    }

    /** 上报：某世界内方块由 from 变为 to（仅材质） */
    public static boolean notifyBlockState(String world, Material from, Material to) {
        return notifyBlockState(world, org.bukkit.Bukkit.createBlockData(from),
                org.bukkit.Bukkit.createBlockData(to));
    }
}