package com.him.dungeons.provider.mob;

import com.him.dungeons.util.DebugUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * MythicMobs 适配器（兼容 4.x 与 5.x）。
 *
 * <p>版本差异：</p>
 * <ul>
 *   <li>4.x：{@code io.lumine.xikage.mythicmobs.MythicMobs#inst()} →
 *       {@code getAPIHelper()}（isMythicMob / isMythicItem / spawnMythicMob）；</li>
 *   <li>5.x：{@code io.lumine.mythic.bukkit.MythicBukkit#inst()} →
 *       {@code getMobManager()} / {@code getItemManager()}。</li>
 * </ul>
 *
 * <p>全部使用反射，编译期不依赖 MythicMobs；每个操作按多签名依次尝试，
 * 命中即缓存，避免重复查找。</p>
 */
public final class MythicMobsProvider implements MobProvider {

    /** 4.x 入口 */
    private static final String V4_MAIN = "io.lumine.xikage.mythicmobs.MythicMobs";
    /** 5.x 入口 */
    private static final String V5_MAIN = "io.lumine.mythic.bukkit.MythicBukkit";

    private Object apiHelper;
    private Object mobManager;
    private Object itemManager;
    private Object plugin;
    private boolean v5;
    private boolean resolved;

    @Override public String name() { return "MythicMobs"; }

    @Override public boolean isAvailable() {
        return Bukkit.getPluginManager().getPlugin("MythicMobs") != null;
    }

    private boolean isV5() {
        try {
            Class.forName(V5_MAIN);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** 解析入口对象（只解析一次） */
    private synchronized void resolve() {
        if (resolved) return;
        resolved = true;
        if (!isAvailable()) return;
        v5 = isV5();
        try {
            if (v5) {
                Object bukkit = Class.forName(V5_MAIN).getMethod("inst").invoke(null);
                plugin = bukkit;
                mobManager = call(bukkit, "getMobManager");
                itemManager = call(bukkit, "getItemManager");
            } else {
                Object mythic = Class.forName(V4_MAIN).getMethod("inst").invoke(null);
                plugin = mythic;
                apiHelper = call(mythic, "getAPIHelper");
            }
        } catch (Throwable t) {
            DebugUtil.debug(null, "MythicMobs 入口解析失败: " + t.getMessage());
        }
    }

    private static Object call(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(method, types);
            return m.invoke(target, args);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object call(Object target, String method) {
        return call(target, method, new Class<?>[0]);
    }

    private static Object tryCall(Object target, String method, Class<?>[] types, Object... args) {
        if (target == null) return null;
        try {
            return target.getClass().getMethod(method, types).invoke(target, args);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object tryCall(Object target, String method) {
        return tryCall(target, method, new Class<?>[0]);
    }

    // ==================== 判定 ====================

    @Override public boolean isCustomMob(Entity entity) {
        resolve();
        if (entity == null || mobManager == null && apiHelper == null) return false;
        try {
            if (v5 && mobManager != null) {
                Object r = call(mobManager, "isMythicMob", new Class<?>[]{Entity.class}, entity);
                return Boolean.TRUE.equals(r);
            }
            if (apiHelper != null) {
                Object r = call(apiHelper, "isMythicMob", new Class<?>[]{Entity.class}, entity);
                return Boolean.TRUE.equals(r);
            }
            // 5.x 兜底：尝试 ActiveMob 类型名
            return customMobName(entity) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override public boolean isCustomItem(ItemStack item) {
        resolve();
        if (item == null) return false;
        try {
            if (v5 && itemManager != null) {
                Object r = call(itemManager, "getMythicItem", new Class<?>[]{ItemStack.class}, item);
                return r != null;
            }
            if (apiHelper != null) {
                Object r = call(apiHelper, "isMythicItem", new Class<?>[]{ItemStack.class}, item);
                return Boolean.TRUE.equals(r);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 取 MythicMobs 类型名（用于配置匹配），非 Mythic 实体返回 null */
    public String customMobName(Entity entity) {
        resolve();
        if (entity == null) return null;
        try {
            if (v5 && mobManager != null) {
                Object active = call(mobManager, "getActiveMob", new Class<?>[]{Entity.class}, entity);
                if (active == null) return null;
                Object type = call(active, "getMobType");
                return type == null ? null : String.valueOf(type);
            }
            if (apiHelper != null) {
                Object active = call(apiHelper, "getActiveMob", new Class<?>[]{Entity.class}, entity);
                if (active == null) return null;
                Object type = call(active, "getMobType");
                return type == null ? null : String.valueOf(type);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ==================== 生成 ====================

    @Override public LivingEntity spawn(String mobName, Location location, int level) {
        resolve();
        if (mobName == null || mobName.isEmpty() || location == null) return null;
        if (mobManager == null && apiHelper == null) return null;

        // 5.x：MobExecutor#spawnMob(String, Location[, double level])
        if (v5 && mobManager != null) {
            LivingEntity e = trySpawn(mobManager, "spawnMob",
                    new Class<?>[]{String.class, Location.class},
                    mobName, location);
            if (e != null) return e;
            e = trySpawn(mobManager, "spawnMob",
                    new Class<?>[]{String.class, Location.class, double.class},
                    mobName, location, (double) level);
            if (e != null) return e;
        }

        // 5.x 旧签名 / 4.x APIHelper
        Object holder = mobManager != null ? mobManager : apiHelper;
        Object opt = call(holder, "getMythicMob", new Class<?>[]{String.class}, mobName);
        if (opt instanceof Optional) opt = ((Optional<?>) opt).orElse(null);
        if (opt != null) {
            LivingEntity e = trySpawn(opt, "spawn",
                    new Class<?>[]{Location.class, double.class}, location, (double) level);
            if (e != null) return e;
            e = trySpawn(opt, "spawn",
                    new Class<?>[]{Location.class, int.class}, location, level);
            if (e != null) return e;
        }

        LivingEntity e = trySpawn(opt, "spawn",
                new Class<?>[]{Location.class, int.class}, location, level);
        if (e != null) return e;
        e = trySpawn(opt, "spawn",
                new Class<?>[]{Location.class}, location);
        if (e != null) return e;

        // 4.x：APIHelper#spawnMythicMob(String, Location, int)
        if (apiHelper != null) {
            e = trySpawn(apiHelper, "spawnMythicMob",
                    new Class<?>[]{String.class, Location.class, int.class}, mobName, location, level);
            if (e != null) return e;
            e = trySpawn(apiHelper, "spawnMythicMob",
                    new Class<?>[]{String.class, Location.class}, mobName, location);
            if (e != null) return e;
        }
        DebugUtil.debug(null, "MythicMobs 生成失败（所有签名均不匹配）: " + mobName);
        return null;
    }

    /** 调用 spawn 类方法并把结果转成 Bukkit LivingEntity（兼容 ActiveMob 包装） */
    private LivingEntity trySpawn(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Object r = call(target, method, types, args);
            if (r == null) return null;
            // 关键：设为 PERSISTENT，否则副本里没玩家时会被立即 despawn
            try {
                Class<?> dm = Class.forName("io.lumine.mythic.core.mobs.DespawnMode");
                Object persistent = Enum.valueOf((Class<Enum>) dm, "PERSISTENT");
                r.getClass().getMethod("setDespawnMode", dm).invoke(r, persistent);
            } catch (Throwable ignored) {
            }
            if (r instanceof LivingEntity) return (LivingEntity) r;
            // ActiveMob → getEntity() → getBukkitEntity()
            Object ent = call(r, "getEntity");
            if (ent != null) {
                Object b = call(ent, "getBukkitEntity");
                if (b instanceof LivingEntity) return (LivingEntity) b;
            }
            Object b = call(r, "getBukkitEntity");
            return b instanceof LivingEntity ? (LivingEntity) b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== 世界开关 ====================

    /** 取世界设置服务（5.x / 4.x 方法名不同） */
    private Object worldService() {
        Object s = tryCall(plugin, "getPerWorldSettingsService");
        if (s == null) s = tryCall(plugin, "getWorldSettingsService");
        if (s == null && mobManager != null) s = tryCall(mobManager, "getWorldSettingsService");
        return s;
    }

    /** 该世界是否启用 MythicMobs（未注册世界默认 true） */
    public boolean isWorldEnabled(World world) {
        resolve();
        if (world == null) return true;
        Object svc = worldService();
        if (svc == null) return true;
        Object r = tryCall(svc, "isWorldEnabled", new Class<?>[]{World.class}, world);
        return !Boolean.FALSE.equals(r);
    }

    /** 启用/禁用某世界的 MythicMobs */
    public boolean setWorldEnabled(World world, boolean enabled) {
        resolve();
        if (world == null) return false;
        Object svc = worldService();
        if (svc == null) return false;
        try {
            svc.getClass().getMethod("setEnabled", World.class, boolean.class)
                    .invoke(svc, world, enabled);
            try { svc.getClass().getMethod("save", World.class).invoke(svc, world); } catch (Exception ignored) {}
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override public void shutdown() {
        apiHelper = null;
        mobManager = null;
        itemManager = null;
        resolved = false;
    }
}