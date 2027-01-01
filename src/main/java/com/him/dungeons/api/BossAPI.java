package com.him.dungeons.api;

import com.him.dungeons.HimDungeons;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Boss 信息查询 API（供 HimDSL 的 {@code $boss(...)$} 占位符反射调用）。
 *
 * <p>带 {@link Player} 参数的版本会优先定位该玩家所在世界的 Boss；
 * 无参版本回退到第一个存活的 Boss，用于兼容旧脚本。</p>
 */
public final class BossAPI {

    private BossAPI() {}

    private static HimDungeons.BossData resolve(Player player) {
        HimDungeons plugin = HimDungeons.getInstance();
        if (plugin == null) return null;

        if (player != null) {
            HimDungeons.BossData data = plugin.getBossData(player.getWorld().getName());
            if (data != null && isValid(data)) return data;
            String world = plugin.getPlayerDungeonWorld(player.getUniqueId());
            if (world != null) {
                data = plugin.getBossData(world);
                if (data != null && isValid(data)) return data;
            }
        }

        for (HimDungeons.BossData data : plugin.dungeonBosses.values()) {
            if (isValid(data)) return data;
        }
        return null;
    }

    private static boolean isValid(HimDungeons.BossData data) {
        LivingEntity entity = data == null ? null : data.entity;
        return entity != null && entity.isValid() && !entity.isDead();
    }

    private static double coord(Player player, int axis) {
        HimDungeons.BossData data = resolve(player);
        if (data == null) return 0.0;
        return switch (axis) {
            case 0 -> data.entity.getLocation().getX();
            case 1 -> data.entity.getLocation().getY();
            default -> data.entity.getLocation().getZ();
        };
    }

    public static double getBossX() { return coord(null, 0); }
    public static double getBossY() { return coord(null, 1); }
    public static double getBossZ() { return coord(null, 2); }

    public static double getBossX(Player player) { return coord(player, 0); }
    public static double getBossY(Player player) { return coord(player, 1); }
    public static double getBossZ(Player player) { return coord(player, 2); }

    public static double getBossYaw(Player player) {
        HimDungeons.BossData data = resolve(player);
        return data == null ? 0.0 : data.entity.getLocation().getYaw();
    }

    public static double getBossPitch(Player player) {
        HimDungeons.BossData data = resolve(player);
        return data == null ? 0.0 : data.entity.getLocation().getPitch();
    }

    public static String getBossWorld(Player player) {
        HimDungeons.BossData data = resolve(player);
        return data == null ? "" : data.entity.getWorld().getName();
    }

    public static double getBossHealth(Player player) {
        HimDungeons.BossData data = resolve(player);
        return data == null ? 0.0 : data.entity.getHealth();
    }

    public static double getBossMaxHealth(Player player) {
        HimDungeons.BossData data = resolve(player);
        return data == null ? 0.0 : data.entity.getMaxHealth();
    }

    public static double getBossYaw() { return getBossYaw(null); }
    public static double getBossPitch() { return getBossPitch(null); }
    public static String getBossWorld() { return getBossWorld(null); }
    public static double getBossHealth() { return getBossHealth(null); }
    public static double getBossMaxHealth() { return getBossMaxHealth(null); }

    /** 当前是否有存活 Boss（供脚本判断） */
    public static boolean hasBoss() {
        return Bukkit.getPluginManager().getPlugin("HimDungeons") != null && resolve(null) != null;
    }
}