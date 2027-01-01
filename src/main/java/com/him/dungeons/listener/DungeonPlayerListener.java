package com.him.dungeons.listener;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.HimDungeons.DungeonInstance;
import com.him.dungeons.generator.ConfigApplier;
import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.api.hook.BlockInteractContext;
import com.him.dungeons.api.hook.BlockPlaceContext;
import com.him.dungeons.api.hook.BlockBreakContext;
import com.him.dungeons.api.hook.EntityDeathContext;
import com.him.dungeons.api.hook.RegionContext;
import com.him.dungeons.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.*;

public class DungeonPlayerListener implements Listener {

    private final HimDungeons plugin;
    private final Map<UUID, Integer> deathCooldownTask = new HashMap<>();
    private BukkitTask bossBoundaryTask;
    private BukkitTask actionBarTask;
    private BukkitTask pickupAndGlowTask;

    public DungeonPlayerListener(HimDungeons plugin) {
        this.plugin = plugin;
        startBossBoundaryTask();
        startActionBarTask();
        startPickupAndGlowTask();
    }

    // ==================== 定时任务 ====================

    private void startBossBoundaryTask() {
        bossBoundaryTask = new BukkitRunnable() {
            @Override public void run() {
                for (HimDungeons.BossData data : plugin.bossesByEntity.values()) {
                    if (data == null || data.bossRoom == null) continue;
                    LivingEntity boss = data.entity;
                    if (boss == null || !boss.isValid() || boss.isDead()) continue;
                    checkBossBoundary(boss, data.bossRoom);
                }
            }
        }.runTaskTimer(plugin, 20L, 2L);
    }

    private void startActionBarTask() {
        actionBarTask = new BukkitRunnable() {
            @Override public void run() {
                for (DungeonInstance inst : plugin.dungeonInstances.values()) {
                    FileConfiguration cfg = ConfigUtil.getDungeonConfig(inst.dungeonName);
                    boolean showProgress = ConfigUtil.isInstanceRoomProgress(cfg);
                    boolean showBossDist = ConfigUtil.isInstanceActionBarBossDistance(cfg);
                    boolean showBossDir = ConfigUtil.isInstanceBossDirection(cfg);
                    boolean showObjDist = ConfigUtil.isInstanceActionBarObjectiveDistance(cfg);
                    boolean compassBoss = ConfigUtil.isInstanceCompassToBoss(cfg);
                    boolean compassObj = ConfigUtil.isInstanceCompassToObjective(cfg);
                    if (!showProgress && !showBossDist && !showBossDir && !showObjDist
                            && !compassBoss && !compassObj) continue;
                    if (inst.placedRooms == null || inst.placedRooms.isEmpty()) continue;

                    Location bossLoc = bossLocation(inst);
                    for (UUID uuid : inst.players) {
                        Player p = Bukkit.getPlayer(uuid);
                        if (p == null || !p.isOnline()) continue;

                        List<String> parts = new ArrayList<>();
                        if (showBossDist && bossLoc != null) {
                            int dist = (int) p.getLocation().distance(bossLoc);
                            parts.add(LanguageManager.get(p, "dungeon.actionbar-boss-distance",
                                    "distance", dist));
                        } else if (showBossDir && bossLoc != null) {
                            String dir = getDirection(p.getLocation(), bossLoc);
                            int dist = (int) p.getLocation().distance(bossLoc);
                            parts.add(LanguageManager.get(p, "boss.direction",
                                    "direction", dir, "distance", dist));
                        }

                        Location objLoc = (plugin.getObjectiveService() == null
                                || (!showObjDist && !compassObj)) ? null
                                : plugin.getObjectiveService().nextTargetLocation(inst, p);
                        if (showObjDist && objLoc != null) {
                            int dist = (int) p.getLocation().distance(objLoc);
                            parts.add(LanguageManager.get(p, "dungeon.actionbar-objective-distance",
                                    "distance", dist));
                        }

                        if (compassBoss && bossLoc != null) {
                            giveNavCompass(p, "boss",
                                    LanguageManager.get(p, "dungeon.compass-boss"), bossLoc);
                        }
                        if (compassObj && objLoc != null) {
                            giveNavCompass(p, "objective",
                                    LanguageManager.get(p, "dungeon.compass-objective"), objLoc);
                        }

                        String msg;
                        if (!parts.isEmpty()) {
                            msg = String.join(" &8| &r", parts);
                        } else if (showProgress) {
                            int inRoom = -1;
                            for (int i = 0; i < inst.placedRooms.size(); i++) {
                                RoomInstance r = inst.placedRooms.get(i);
                                if (AABBUtil.contains(r.aabb,
                                        p.getLocation().getBlockX(),
                                        p.getLocation().getBlockY(),
                                        p.getLocation().getBlockZ())) {
                                    inRoom = i; break;
                                }
                            }
                            int total = inst.placedRooms.size();
                            if (inRoom >= 0) {
                                msg = LanguageManager.get(p, "dungeon.room-progress",
                                        "current", inRoom + 1, "total", total);
                            } else {
                                msg = LanguageManager.get(p, "dungeon.room-progress-unknown", "total", total);
                            }
                        } else {
                            msg = null;
                        }
                        if (msg != null) {
                            p.spigot().sendMessage(
                                    net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(msg));
                        }
                    }
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    /** Boss 房间位置：优先生成时记录的中心，其次 Boss 实体，最后从房间列表兜底 */
    private Location bossLocation(DungeonInstance inst) {
        Location fromEntity = findBossLocation(inst);
        if (fromEntity != null) return fromEntity;
        if (inst.bossRoomLocation != null) return inst.bossRoomLocation;
        if (inst.placedRooms != null) {
            for (RoomInstance r : inst.placedRooms) {
                if (r.roomType != null && r.roomType.toLowerCase().startsWith("boss")) {
                    return new Location(r.anchor.getWorld(),
                            (r.aabb.minX + r.aabb.maxX) / 2.0,
                            (r.aabb.minY + r.aabb.maxY) / 2.0,
                            (r.aabb.minZ + r.aabb.maxZ) / 2.0);
                }
            }
        }
        return null;
    }

    /**
     * 发放/更新导航指南针。用 PDC 标记种类，读取背包中已有的指南针并只更新 lodestone，
     * 避免每秒覆盖玩家手里的物品。lodestone 未追踪时指南针永远指向目标坐标。
     */
    private void giveNavCompass(Player p, String kind, String displayName, Location target) {
        try {
            org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(plugin, "nav_compass");
            for (int i = 0; i < p.getInventory().getSize(); i++) {
                ItemStack it = p.getInventory().getItem(i);
                if (it == null || it.getType() != Material.COMPASS || !it.hasItemMeta()) continue;
                String v = it.getItemMeta().getPersistentDataContainer()
                        .get(key, org.bukkit.persistence.PersistentDataType.STRING);
                if (!kind.equals(v)) continue;
                if (updateCompass(it, target)) p.getInventory().setItem(i, it);
                return;
            }
            ItemStack compass = new ItemStack(Material.COMPASS);
            org.bukkit.inventory.meta.ItemMeta meta = compass.getItemMeta();
            if (meta == null) return;
            meta.setDisplayName(displayName);
            meta.getPersistentDataContainer().set(key,
                    org.bukkit.persistence.PersistentDataType.STRING, kind);
            if (meta instanceof org.bukkit.inventory.meta.CompassMeta cm) {
                cm.setLodestone(target);
                cm.setLodestoneTracked(false);
            }
            compass.setItemMeta(meta);
            p.getInventory().addItem(compass);
            p.updateInventory();
        } catch (Throwable ignored) {
        }
    }

    private boolean updateCompass(ItemStack it, Location target) {
        try {
            org.bukkit.inventory.meta.ItemMeta meta = it.getItemMeta();
            if (!(meta instanceof org.bukkit.inventory.meta.CompassMeta cm)) return false;
            Location cur = cm.getLodestone();
            if (cur != null && cur.getWorld() != null
                    && cur.getWorld().equals(target.getWorld())
                    && cur.distanceSquared(target) < 4.0) {
                return false;
            }
            cm.setLodestone(target);
            cm.setLodestoneTracked(false);
            it.setItemMeta(cm);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void startPickupAndGlowTask() {
        pickupAndGlowTask = new BukkitRunnable() {
            @Override public void run() {
                for (DungeonInstance inst : plugin.dungeonInstances.values()) {
                    FileConfiguration cfg = ConfigUtil.getDungeonConfig(inst.dungeonName);
                    boolean doPickup = ConfigUtil.isInstanceAutoPickup(cfg);
                    boolean doGlow = ConfigUtil.isInstancePartyGlow(cfg);
                    if (!doPickup && !doGlow) continue;

                    for (UUID uuid : inst.players) {
                        Player p = Bukkit.getPlayer(uuid);
                        if (p == null || !p.isOnline()) continue;

                        if (doPickup) {
                            for (Entity near : p.getNearbyEntities(2.5, 2.5, 2.5)) {
                                if (near instanceof Item item && item.getTicksLived() > 5) {
                                    p.getInventory().addItem(item.getItemStack());
                                    item.remove();
                                }
                            }
                        }
                        if (doGlow) {
                            for (UUID mate : inst.players) {
                                if (mate.equals(uuid)) continue;
                                Player m = Bukkit.getPlayer(mate);
                                if (m != null && m.isOnline()
                                        && !m.hasPotionEffect(PotionEffectType.GLOWING)) {
                                    m.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,
                                            Integer.MAX_VALUE, 0, false, false, false));
                                }
                            }
                        }
                    }
                }
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    private Location findBossLocation(DungeonInstance inst) {
        for (HimDungeons.BossData d : plugin.bossesByEntity.values()) {
            if (d == null || d.entity == null || !inst.worldName.equals(d.worldName)) continue;
            if (!d.entity.isValid() || d.entity.isDead()) continue;
            return d.entity.getLocation();
        }
        return null;
    }

    private String getDirection(Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector()).normalize();
        double angle = Math.atan2(-d.getX(), d.getZ());
        double degrees = Math.toDegrees(angle);
        if (degrees < 0) degrees += 360;
        String[] dirs = {"N", "NW", "W", "SW", "S", "SE", "E", "NE"};
        return dirs[(int) Math.round(degrees / 45.0) % 8];
    }

    private void checkBossBoundary(LivingEntity entity, RoomInstance bossRoom) {
        AABBUtil.AABB aabb = bossRoom.aabb;
        Location loc = entity.getLocation();
        double margin = 0.5;
        if (loc.getX() < aabb.minX + margin || loc.getX() > aabb.maxX - margin ||
                loc.getY() < aabb.minY || loc.getY() > aabb.maxY ||
                loc.getZ() < aabb.minZ + margin || loc.getZ() > aabb.maxZ - margin) {
            entity.teleport(new Location(entity.getWorld(),
                    (aabb.minX + aabb.maxX) / 2,
                    (aabb.minY + aabb.maxY) / 2,
                    (aabb.minZ + aabb.maxZ) / 2));
        }
    }

    // ==================== 命令 / 方块 / 交互 ====================

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        if (!a.isCommandAllowed(e.getMessage())) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.command-denied");
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        if (!a.isBuildAllowed(e.getBlockPlaced().getType())) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.place-denied");
            return;
        }
        if (!a.isSlimefunAllowed() && SoftDependencyUtil.isSlimefunItem(p.getInventory().getItemInMainHand())) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.slimefun-blocked");
            return;
        }
        // ★ 触发 BlockPlace 钩子
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst != null && inst.hookContext != null) {
            BlockPlaceContext bpc = new BlockPlaceContext(
                    inst.hookContext, p, e.getBlockPlaced(), e.getItemInHand());
            plugin.getHookRegistry().fireBlockPlace(bpc);
            if (bpc.cancelled) e.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        if (!a.isBreakAllowed(e.getBlock().getType())) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.break-denied");
            return;
        }
        if (!a.isSlimefunAllowed() && SoftDependencyUtil.isSlimefunItem(new ItemStack(e.getBlock().getType()))) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.slimefun-break-blocked");
            return;
        }
        // ★ 触发 BlockBreak 钩子
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst != null && inst.hookContext != null) {
            BlockBreakContext bbc = new BlockBreakContext(inst.hookContext, p, e.getBlock());
            plugin.getHookRegistry().fireBlockBreak(bbc);
            if (bbc.cancelled) e.setCancelled(true);
        }
    }
    @EventHandler
    public void onEntityDeath(org.bukkit.event.entity.EntityDeathEvent e) {
        org.bukkit.entity.LivingEntity entity = e.getEntity();
        String worldName = entity.getWorld().getName();
        if (!plugin.isDungeonWorld(worldName)) return;
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null || inst.hookContext == null) return;

        EntityDeathContext edc = new EntityDeathContext(
                inst.hookContext, entity, entity.getKiller());
        plugin.getHookRegistry().fireEntityDeath(edc);
        if (edc.cancelled) {
            e.getDrops().clear();
            e.setDroppedExp(0);
            return;
        }
        if (!edc.dropItems) e.getDrops().clear();
        if (!edc.dropExp)   e.setDroppedExp(0);
    }

    /**
     * 导航指南针只用于指向目标，禁止对其做方块交互。
     * 否则 WorldEdit 等插件会把任意指南针当作导航魔杖，左/右键方块直接传送玩家。
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onNavCompassInteract(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK) return;
        if (!isNavCompass(e.getItem())) return;
        e.setCancelled(true);
        e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        e.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
    }

    private boolean isNavCompass(ItemStack it) {
        if (it == null || it.getType() != Material.COMPASS || !it.hasItemMeta()) return false;
        try {
            org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(plugin, "nav_compass");
            return it.getItemMeta().getPersistentDataContainer()
                    .get(key, org.bukkit.persistence.PersistentDataType.STRING) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;

        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
            Material m = e.getClickedBlock().getType();
            if (isInteractive(m) && !a.isInteractionAllowed(m)) {
                e.setCancelled(true);
                MessageUtil.sendError(p, "listener.interact-denied");
                return;
            }
        }
        ItemStack item = e.getItem();
        if (item == null) return;
        if (!a.isSlimefunAllowed() && SoftDependencyUtil.isSlimefunItem(item)) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.slimefun-blocked");
            return;
        }
        if (!a.isMythicMobsAllowed() && SoftDependencyUtil.isMythicMobsItem(item)) {
            e.setCancelled(true);
            MessageUtil.sendError(p, "listener.mythicmobs-blocked");
            return;
        }

        // ★ 触发 BlockInteract 钩子
        if (e.getClickedBlock() != null) {
            DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
            if (inst != null && inst.hookContext != null) {
                BlockInteractContext bic = new BlockInteractContext(
                        inst.hookContext, p, e.getClickedBlock(), e.getAction());
                plugin.getHookRegistry().fireBlockInteract(bic);
                if (bic.cancelled) {
                    e.setCancelled(true);
                }
            }
        }
    }

    private boolean isInteractive(Material mat) {
        if (mat == null) return false;
        String n = mat.name();
        return n.contains("CHEST") || n.contains("BARREL") || n.contains("SHULKER_BOX")
                || n.contains("FURNACE") || n.contains("SMOKER") || n.contains("BLAST_FURNACE")
                || n.contains("HOPPER") || n.contains("DROPPER") || n.contains("DISPENSER")
                || n.contains("CRAFTING_TABLE") || n.contains("ANVIL") || n.contains("GRINDSTONE")
                || n.contains("ENCHANTING_TABLE") || n.contains("BREWING_STAND") || n.contains("CAULDRON")
                || n.contains("BEACON") || n.contains("LECTERN") || n.contains("CARTOGRAPHY_TABLE")
                || n.contains("SMITHING_TABLE") || n.contains("STONECUTTER") || n.contains("LOOM")
                || n.contains("BUTTON") || n.contains("LEVER") || n.contains("PRESSURE_PLATE")
                || n.contains("DOOR") || n.contains("TRAPDOOR") || n.contains("FENCE_GATE")
                || n.endsWith("_BED") || n.contains("JUKEBOX") || n.contains("NOTE_BLOCK")
                || n.contains("REPEATER") || n.contains("COMPARATOR") || n.contains("DAYLIGHT_DETECTOR")
                || n.contains("RESPAWN_ANCHOR") || n.contains("CONDUIT") || n.contains("BELL")
                || n.contains("CAMPFIRE") || n.contains("FLOWER_POT") || n.endsWith("_CAKE")
                || n.contains("COMMAND_BLOCK");
    }

    // ==================== 实体生成 / 伤害 ====================

    @EventHandler
    public void onEntitySpawn(org.bukkit.event.entity.CreatureSpawnEvent e) {
        Entity entity = e.getEntity();
        String worldName = entity.getWorld().getName();
        if (!plugin.isDungeonWorld(worldName)) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        FileConfiguration cfg = inst == null ? null : ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (cfg == null) return;

        // MythicMobs 拦截（统一读 mythicMobs.enabled，兼容旧字段）
        boolean mmAllowed = ConfigUtil.isMythicMobsEnabled(cfg);
        boolean isMM = SoftDependencyUtil.isMythicMobsEntity(entity);
        if (!mmAllowed && isMM) {
            e.setCancelled(true);
            return;
                        }
        if (isMM) return;   // 允许后不再受生成率/上限限制

        // 命令 / 自定义生成不限制
        org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason = e.getSpawnReason();
        if (reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.COMMAND
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.EGG) {
            return;
        }

        // 怪物生成率 / 单房间上限
        if (!(entity instanceof Monster) && !(entity instanceof Slime)) return;
        double rate = ConfigUtil.getInstanceMobSpawnRate(cfg);
        if (rate < 1.0 && Math.random() > rate) {
            e.setCancelled(true);
            return;
        }
        int max = ConfigUtil.getInstanceMaxMobsPerRoom(cfg);
        Location loc = entity.getLocation();
        int count = 0;
        for (Entity other : entity.getWorld().getNearbyEntities(loc, 15, 10, 15)) {
            if (other instanceof Monster || other instanceof Slime) count++;
        }
        if (count > max) e.setCancelled(true);
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player p) attacker = p;
        else if (e.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) attacker = p;
        if (attacker == null || attacker.equals(victim)) return;

        String worldName = plugin.getPlayerDungeonWorld(victim.getUniqueId());
        if (worldName == null || !worldName.equals(plugin.getPlayerDungeonWorld(attacker.getUniqueId()))) return;
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null) return;
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ConfigUtil.isInstanceFriendlyFire(cfg)) {
            e.setCancelled(true);
        }
    }

    // ==================== 移动（存档点更新） ====================

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        Location to = e.getTo(), from = e.getFrom();
        if (to.getBlockX() == from.getBlockX() && to.getBlockY() == from.getBlockY() && to.getBlockZ() == from.getBlockZ()) return;

        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null || inst.placedRooms == null) return;

        RoomInstance toRoom = null, fromRoom = null;
        for (RoomInstance r : inst.placedRooms) {
            if (toRoom == null && AABBUtil.contains(r.aabb, to.getBlockX(), to.getBlockY(), to.getBlockZ()))
                toRoom = r;
            if (fromRoom == null && AABBUtil.contains(r.aabb, from.getBlockX(), from.getBlockY(), from.getBlockZ()))
                fromRoom = r;
            if (toRoom != null && fromRoom != null) break;
        }

        // ★ 触发 Region 进入/离开钩子
        if (inst.hookContext != null && toRoom != fromRoom) {
            if (fromRoom != null) {
                plugin.getHookRegistry().fireRegionLeave(
                        new RegionContext(inst.hookContext, p, fromRoom, toRoom, RegionContext.Phase.LEAVE));
            }
            if (toRoom != null) {
                plugin.getHookRegistry().fireRegionEnter(
                        new RegionContext(inst.hookContext, p, toRoom, fromRoom, RegionContext.Phase.ENTER));
            }
        }

        if (toRoom == null) return;
        RoomInstance current = toRoom;
RoomConfig roomCfg = RoomConfigReader.read(inst.dungeonName, current.baseName);
if (roomCfg == null || roomCfg.checkpoint == null) return;
Vector v = roomCfg.checkpoint;
        Pos3 rel = Pos3.at(v.getX(), v.getY(), v.getZ());
        Pos3 rot = TransformUtil.rotatePos(rel, current.rotationTimes);
        plugin.setPlayerCheckpoint(p.getUniqueId(), current.anchor.clone()
                .add(rot.getX(), rot.getY(), rot.getZ()));
    }

    // ==================== 死亡 / 重生 ====================

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null) return;
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (cfg == null) return;
        if (inst.runStats != null) inst.runStats.recordDeath(p.getUniqueId());
        String mode = ConfigUtil.getInstanceRespawnMode(cfg);
        int cooldown = ConfigUtil.getInstanceDeathCooldown(cfg);

        if ("spectator".equals(mode)) {
            if (ConfigUtil.isInstanceAllowSpectatorAfterDeath(cfg)) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && p.isDead()) p.spigot().respawn();
                    if (p.isOnline()) p.setGameMode(GameMode.SPECTATOR);
                    MessageUtil.sendMessage(p, "session.respawn-spectator");
                }, cooldown * 20L);
            } else {
                // 等同 lobby
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && p.isDead()) p.spigot().respawn();
                }, cooldown * 20L);
            }
            return;
        }

        // checkpoint / lobby：延迟自动复活（PlayerRespawnEvent 决定位置）
        if (cooldown > 0) {
            MessageUtil.sendMessage(p, "session.death-cooldown", "seconds", cooldown);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn();
        }, cooldown * 20L);
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        String worldName = plugin.getPlayerDungeonWorld(p.getUniqueId());
        if (worldName == null) return;
        DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null) return;
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (cfg == null) return;
        String mode = ConfigUtil.getInstanceRespawnMode(cfg);

        if ("checkpoint".equals(mode)) {
            Location cp = plugin.getPlayerCheckpoint(p.getUniqueId());
            if (cp != null && cp.getWorld() != null && worldName.equals(cp.getWorld().getName())) {
                e.setRespawnLocation(cp);
                return;
            }
            if (inst.spawnLocation != null) e.setRespawnLocation(inst.spawnLocation);
            return;
        }

        if ("lobby".equals(mode)) {
            e.setRespawnLocation(Bukkit.getWorlds().get(0).getSpawnLocation());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && p.getWorld().getName().equals(worldName)) {
                    plugin.getSessionService().leave(p);
                }
            });
            return;
        }

        // spectator：保留在本地牢世界
        if ("spectator".equals(mode) && ConfigUtil.isInstanceAllowSpectatorAfterDeath(cfg)) {
            e.setRespawnLocation(p.getLocation());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) p.setGameMode(GameMode.SPECTATOR);
            });
        }
    }

    // ==================== 爆炸 ====================

    @EventHandler
    public void onExplosionPrime(ExplosionPrimeEvent e) {
        String worldName = e.getEntity().getWorld().getName();
        if (!plugin.isDungeonWorld(worldName)) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        if (modeOf(a, e.getEntity().getType()) == ConfigUtil.ExplosionMode.DENY) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent e) {
        String worldName = e.getEntity().getWorld().getName();
        if (!plugin.isDungeonWorld(worldName)) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        switch (modeOf(a, e.getEntity().getType())) {
            case ALLOW -> { }
            case DAMAGE_ONLY -> e.blockList().clear();
            case DENY -> e.setCancelled(true);
        }
    }

    private ConfigUtil.ExplosionMode modeOf(ConfigApplier a, EntityType type) {
        boolean isTnt = type == EntityType.TNT || type == EntityType.TNT_MINECART;
        return isTnt ? a.getTntExplosionMode() : a.getEntityExplosionMode();
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        String worldName = e.getBlock().getWorld().getName();
        if (!plugin.isDungeonWorld(worldName)) return;
        ConfigApplier a = plugin.getConfigApplier(worldName);
        if (a == null) return;
        switch (a.getBlockExplosionMode()) {
            case ALLOW -> { }
            case DAMAGE_ONLY -> e.blockList().clear();
            case DENY -> e.setCancelled(true);
        }
    }

}