package com.him.dungeons.generator;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.util.*;
import com.him.dungeons.generator.ConfigApplier;
import com.him.dungeons.listener.*;
import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.generator.RoomTypeRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.Inventory;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

import java.util.stream.Collectors;
import com.him.dungeons.HimDungeons.DungeonInstance;
import com.him.dungeons.api.hook.BossHookContext;
import com.him.dungeons.api.hook.ChestFillContext;
import com.him.dungeons.api.hook.DungeonContext;
import com.him.dungeons.api.hook.RoomContext;
import com.him.dungeons.api.hook.RoomSelectContext;
import com.him.dungeons.schematic.*;
import com.him.dungeons.api.hook.*;


import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class DungeonGenerator {

    private final HimDungeons plugin;
    private final String dungeonName;
    private final Player player;
    private final FileConfiguration instanceConfig;
    private final ConfigApplier configApplier;
    private Map<String, List<ResourceUtil.RoomEntry>> roomPool;
    private final Set<String> usedRoomBaseNames = new HashSet<>();
    private final boolean testMode;
    private volatile DungeonContext hookContext;
    private final Random chestRandom = new Random();

    private World world;
    private List<RoomInstance> placedRooms;
    /** 各房间基础名已生成次数 */
    private final Map<String, Integer> placedCounts = new HashMap<>();
    /** 各装饰（按 structure 键）在整个地牢中已出现次数 */
    private final Map<String, Integer> decoCounts = new HashMap<>();
    /** 本次生成允许的非 fallback 房间总预算（含 boss），用于 minCount 配额耗尽判断 */
    private int maxRoomsBudget = Integer.MAX_VALUE;
    /** 最近一次放置的房间基础名，用于避免同类房间连续出现 */
    private String lastPlacedBase;

    /** 前瞻分支当前深度提示（-1 表示不在前瞻分支中），用于按深度偏好门数 */
    private int branchDepthHint = -1;
    private int branchMaxDepthHint = 0;
    private boolean terminalRoomHint = false;
    private boolean terminalRoomOnly = false;
    private CorridorBuilder corridorBuilder;
    private final Map<Pos3, BlockData> virtualBlocks = new LinkedHashMap<>();
    private final List<Pos3[]> corridorLinks = new ArrayList<>();
    private final List<AABBUtil.AABB> corridorFootprints = new ArrayList<>();
    private int sealedDoorCount = 0;
    private Integer minHeightLimit;
    private Integer maxHeightLimit;
    private RoomInstance startRoom;
    private final Random rand = new Random();
    private static final int PROGRESS_BAR_LENGTH = 200;

    public DungeonGenerator(HimDungeons plugin, String dungeonName, Player player) {
        this(plugin, dungeonName, player, false);
    }

    public DungeonGenerator(HimDungeons plugin, String dungeonName, Player player, boolean testMode) {
        this.plugin = plugin;
        this.dungeonName = dungeonName;
        this.player = player;
        this.testMode = testMode;
        this.instanceConfig = ConfigUtil.getDungeonConfig(dungeonName);
        if (this.instanceConfig == null) {
            throw new IllegalArgumentException("地牢配置不存在: " + dungeonName);
        }
        this.configApplier = new ConfigApplier(plugin, dungeonName, player, instanceConfig);
        this.corridorBuilder = new CorridorBuilder(plugin, dungeonName, instanceConfig);
    }

    public void generate(Consumer<Boolean> callback) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, () -> generate(callback));
            return;
        }

        hookContext = new DungeonContext(dungeonName, player, testMode, instanceConfig);
        reportProgress(0);
        plugin.getHookRegistry().fireBeforeCreateWorld(hookContext);

        String targetName = "dungeon_" + dungeonName
                + (testMode ? "_test_" : "_") + System.currentTimeMillis();

        // ===== 尝试池子 + 缓存 =====
        String poolName = null;
        PrecomputedDungeon pre = null;
        World newWorld = null;

        if (!testMode) {
            poolName = plugin.borrowPoolWorldName(dungeonName);
            if (poolName != null) {
                pre = plugin.takePoolPrecomputed(poolName);
                newWorld = plugin.consumePoolWorldAs(poolName, targetName);
                if (newWorld == null) {
                    DebugUtil.debug(player, "池子 %s 消费失败，回退完整生成", poolName);
                    pre = null;
                } else {
                    DebugUtil.debug(player, "借用池子 %s -> %s（缓存: %s）",
                            poolName, targetName, pre != null ? "有" : "无");
                    plugin.replenishPoolAsync();
                }
            }
        }

        if (newWorld == null) {
            try {
                newWorld = WorldUtil.createVoidWorld(targetName);
            } catch (Exception e) {
                DebugUtil.debug(player, "世界创建失败: %s", e.getMessage());
                clearProgressBar();
                if (callback != null) callback.accept(false);
                return;
            }
        }

        world = newWorld;
        if (world == null) {
            clearProgressBar();
            if (callback != null) callback.accept(false);
            return;
        }

        hookContext.world = world;
        hookContext.worldName = targetName;
        plugin.addCreatedWorld(targetName);

        try {
            WorldUtil.applyWorldSettings(world, instanceConfig);
            reportProgress(20);
            plugin.getHookRegistry().fireAfterCreateWorld(hookContext);
        } catch (Exception e) {
            DebugUtil.debug(player, "世界设置异常: %s", e.getMessage());
            clearProgressBar();
            if (callback != null) callback.accept(false);
            return;
        }

        // ===== 有缓存 → 直接粘贴 =====
        if (pre != null) {
            pastePrecomputed(pre, callback);
            return;
        }

        // ===== 无缓存 → 完整生成 =====
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                boolean success = generateAsync();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (callback != null) callback.accept(success);
                });
            } catch (Exception e) {
                e.printStackTrace();
                DebugUtil.debug(player, "生成异常: %s", e.getMessage());
                clearProgressBar();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (world != null) WorldUtil.deleteWorldAndRelease(world);
                    if (callback != null) callback.accept(false);
                });
            }
        });
    }

    private boolean generateAsync() throws Exception {
        DebugUtil.debug(player, "开始生成地牢: %s", dungeonName);
        plugin.getHookRegistry().fireBeforeGenerate(hookContext);

        placedRooms = new ArrayList<>();
        placedCounts.clear();
        decoCounts.clear();
        virtualBlocks.clear();
        corridorLinks.clear();
        corridorFootprints.clear();
        sealedDoorCount = 0;
        lastPlacedBase = null;
        maxRoomsBudget = Integer.MAX_VALUE;
        minHeightLimit = ConfigUtil.getInstanceMinHeight(instanceConfig);
        maxHeightLimit = ConfigUtil.getInstanceMaxHeight(instanceConfig);
        roomPool = new HashMap<>();
        RoomTypeRegistry registry = RoomTypeRegistry.load(dungeonName);
        if (!registry.healthy()) {
    DebugUtil.debug(player, "地牢配置不健康: %s", registry.healthErrors());
    plugin.getLogger().warning("[地牢] " + dungeonName + " 配置不健康: "
            + registry.healthErrors() + "（生成可能失败）");
}
roomPool.put("start",    registry.byPool("start"));
roomPool.put("boss",     registry.byPool("boss"));
roomPool.put("fallback", registry.byPool("fallback"));
        roomPool.put("normal",   registry.byPool("normal"));
        ensureMaxRooms();
        configApplier.prepare();
        reportProgress(22);

        startRoom = placeStartRoom();
        if (startRoom == null) { DebugUtil.debug(player, "起始房间放置失败"); throw new RuntimeException("无法放置起始房间"); }
        placedRooms.add(startRoom);
        fireRoomPlaced(startRoom);
        DebugUtil.debug(player, "起始房间放置成功，锚点 %s，门数量 %d", startRoom.anchor, startRoom.doors.size());
        reportProgress(24);

        int maxRooms = ConfigUtil.getInstanceMaxRoomAmount(instanceConfig);
        if (minRoomsRequired > maxRooms) {
            maxRooms = minRoomsRequired;
            DebugUtil.debug(player, "minCount 总需求 %d > maxRooms，已提升 maxRooms", minRoomsRequired);
        }
        maxRoomsBudget = maxRooms;
        int minRooms = ConfigUtil.getInstanceMinRoomAmount(instanceConfig);
        int maxDepth = ConfigUtil.getInstanceDfsMaxDeep(instanceConfig);
        int[] bossRange = ConfigUtil.getInstanceStartToBossRoomAmount(instanceConfig);
        int pathMin = bossRange[0];
        int pathMax = bossRange.length > 1 ? bossRange[1] : bossRange[0];
        DebugUtil.debug(player, "参数: minRooms=%d, maxRooms=%d, maxDepth=%d, pathMin=%d, pathMax=%d",
                minRooms, maxRooms, maxDepth, pathMin, pathMax);

        DebugUtil.debug(player, "开始生成主路径 (start → boss) 通路...");
        boolean bossPlaced = generateMainPath(pathMin, pathMax, maxRooms);
        if (!bossPlaced) { DebugUtil.debug(player, "主路径生成失败"); throw new RuntimeException("无法生成主路径"); }
        DebugUtil.debug(player, "主路径完成，当前非fallback房间数 %d", countNonFallbackRooms());
        reportProgress(25);

        DebugUtil.debug(player, "开始从主路径空门作为根节点进行BFS分支拓展...");
        generateBranches(minRooms, maxRooms, maxDepth);
        DebugUtil.debug(player, "BFS分支拓展完成，当前非fallback房间数 %d", countNonFallbackRooms());
        reportProgress(27);

        preMatchEmptyDoors();
        if (corridorBuilder.isCorridorEnabled()) {
            connectEmptyDoorsWithCorridors();
        }

        DebugUtil.debug(player, "开始为所有未连接的房间空门接入fallback封堵...");
        int fallbackCount = fillAllEmptyDoorsWithFallback();
        DebugUtil.debug(player, "Fallback封堵完成，总fallback房间数 %d", fallbackCount);
        reportProgress(28);

        if (ConfigUtil.isInstanceBfsCheckEnabled(instanceConfig)) {
            DebugUtil.debug(player, "开始连通性检查 ...");
            if (!checkConnectivity()) { DebugUtil.debug(player, "连通性检查失败"); throw new RuntimeException("逻辑连通性检查失败"); }
            DebugUtil.debug(player, "连通性检查通过");
        }
        reportProgress(30);

        // 房间最小生成次数校验：不满足则整体失败
        if (!validateMinCounts()) {
            throw new RuntimeException("房间最小生成次数未满足");
        }

        hookContext.placedRooms = placedRooms;
        plugin.getHookRegistry().fireAfterGenerate(hookContext);

        DebugUtil.debug(player, "开始粘贴所有房间 ...");
        reportProgress(30);
        plugin.getHookRegistry().fireBeforePaste(hookContext);
        CompletableFuture<Void> pasteFuture = pasteAllRoomsAsync();
        pasteFuture.join();
        plugin.getHookRegistry().fireAfterPaste(hookContext);
        DebugUtil.debug(player, "粘贴完成");
        spawnMythicRoomMobs();
        applySlimefunWorldSetting();
        applyMythicWorldSetting();
        reportProgress(100);

        Bukkit.getScheduler().runTask(plugin, () -> {
Location spawnLoc = startRoom.anchor.clone();
RoomConfig startCfg = RoomConfigReader.read(dungeonName, startRoom.baseName);
DebugUtil.debug(player,
        "startRoom.baseName=[%s]  startCfg=%s  startCfg.spawn=%s  anchor=%s",
        startRoom.baseName,
        startCfg == null ? "NULL_CFG" : "OK",
        startCfg == null ? "-" : startCfg.spawn,
        startRoom.anchor);
if (startCfg != null && startCfg.spawn != null) {
    Vector relativeSpawn = startCfg.spawn;
    Pos3 relativeVec = Pos3.at(relativeSpawn.getX(), relativeSpawn.getY(), relativeSpawn.getZ());
    Pos3 rotated = TransformUtil.rotatePos(relativeVec, startRoom.rotationTimes);
    spawnLoc.add(rotated.getX(), rotated.getY(), rotated.getZ());
}
spawnLoc.setX(spawnLoc.getBlockX() + 0.5);
spawnLoc.setZ(spawnLoc.getBlockZ() + 0.5);

            HimDungeons.DungeonInstance instance = new HimDungeons.DungeonInstance(
                    dungeonName, world.getName(), spawnLoc);
            instance.placedRooms = new ArrayList<>(placedRooms);
            instance.deepCloneActive = ConfigUtil.isInstanceDeepCloneInventory(instanceConfig);
            instance.hookContext = hookContext;

            plugin.dungeonInstances.put(world.getName(), instance);
            if (plugin.getObjectiveService() != null) {
                plugin.getObjectiveService().reset(world.getName());
                plugin.getObjectiveService().recordTargets(instance);
            }
            if (!testMode) plugin.dungeonNameToWorld.put(dungeonName, world.getName());
            plugin.registerConfigApplier(world.getName(), configApplier);
            plugin.registerDungeonWorld(world.getName(), dungeonName);
            plugin.setWorldPrefix(world.getName(), ConfigUtil.getInstanceMsgPrefix(instanceConfig));
            if (!testMode) plugin.runDungeonScripts(dungeonName, world.getName());
            
            hookContext.spawnLocation = spawnLoc;

            plugin.getHookRegistry().fireDungeonReady(hookContext);

            if (!plugin.getSessionService().enter(player, instance)) {
                MessageUtil.sendError(player, "dungeon.enter-denied");
                plugin.forceFinishDungeon(instance);
                return;
            }
            fillChestsBatch(placedRooms);
            DebugUtil.debug(player, "玩家已进入地牢，deepClone=%s", instance.deepCloneActive);

            RoomInstance bossRoom = findBossRoom();
            if (bossRoom != null) {
                instance.bossRoomLocation = centerOfRoom(bossRoom, world);
                spawnBossEntity(bossRoom, world);
            }

            int timeSeconds = ConfigUtil.getInstanceTime(instanceConfig);
if (timeSeconds > 0) {
    List<Integer> warns = ConfigUtil.getInstanceCountdownWarn(instanceConfig);
    String timeoutAction = ConfigUtil.getInstanceTimeoutAction(instanceConfig);
    scheduleCountdown(world.getName(), timeSeconds, warns, timeoutAction);
}

            MessageUtil.sendMessage(player, "dungeon.generated",
                    "dungeon", dungeonName,
                    "rooms", countNonFallbackRooms(),
                    "fallback", fallbackCount);
        });
        NmsFastPaster.startLightRefreshTask(world);
        return true;
    }

private RoomInstance findBossRoom() {
    for (RoomInstance room : placedRooms) {
        if ("boss".equalsIgnoreCase(room.roomType)) return room;
    }
    // 兜底：旧构造可能把 baseName 当 roomType
    for (RoomInstance room : placedRooms) {
        if (room.baseName.toLowerCase().startsWith("boss")) return room;
    }
    return null;
}

/** 房间 AABB 中心（世界坐标），用于导航距离/指南针 */
private static Location centerOfRoom(RoomInstance room, World world) {
    if (room == null || room.aabb == null || world == null) return null;
    com.him.dungeons.util.AABBUtil.AABB a = room.aabb;
    return new Location(world,
            (a.minX + a.maxX) / 2.0,
            (a.minY + a.maxY) / 2.0,
            (a.minZ + a.maxZ) / 2.0);
}
/**
 * 双向连接约束检查。
 *
 * <p>语义：A.allow 单向声明 + 双向 deny。任一方的 deny 否决即失败。</p>
 */
private boolean checkConnect(YamlDoorUtil.DoorAnchor currentDoor,
                              RoomInstance currentRoom,
                              YamlDoorUtil.DoorAnchor candDoor,
                              RoomConfig candConfig) {
    if (currentDoor.connect != null
            && !currentDoor.connect.permits(
                    candConfig.baseName, candConfig.type, candDoor.id)) {
        return false;
    }
    if (candDoor.connect != null
            && !candDoor.connect.permits(
                    currentRoom.baseName, currentRoom.type, currentDoor.id)) {
        return false;
    }
    return true;
}
    private static int toInt(Object o, int def) {
        try { return Integer.parseInt(String.valueOf(o).trim()); }
        catch (Exception e) { return def; }
    }

    private static double toDouble(Object o, double def) {
        try { return Double.parseDouble(String.valueOf(o).trim()); }
        catch (Exception e) { return def; }
    }

    /** 按配置启用/禁用该地牢世界的 Slimefun */
    private void applySlimefunWorldSetting() {
        com.him.dungeons.provider.item.SlimefunItemProvider sf =
                com.him.dungeons.provider.ProviderRegistry.itemProvider()
                        instanceof com.him.dungeons.provider.item.SlimefunItemProvider s ? s : null;
        if (sf == null || !sf.isAvailable() || world == null) return;
        boolean enabled = ConfigUtil.isSlimefunEnabled(instanceConfig);
        if (sf.isWorldEnabled(world) != enabled) {
            sf.setWorldEnabled(world, enabled);
            DebugUtil.debug(player, "Slimefun 世界开关: %s -> %s", world.getName(), enabled);
        }
    }

    /** 按配置启用/禁用该地牢世界的 MythicMobs（解决“世界里不刷怪”） */
    private void applyMythicWorldSetting() {
        com.him.dungeons.provider.mob.MythicMobsProvider mm =
                com.him.dungeons.provider.ProviderRegistry.mythicMobs();
        if (mm == null || !mm.isAvailable() || world == null) return;
        boolean enabled = ConfigUtil.isMythicMobsEnabled(instanceConfig);
        if (mm.isWorldEnabled(world) != enabled) {
            mm.setWorldEnabled(world, enabled);
            DebugUtil.debug(player, "MythicMobs 世界开关: %s -> %s", world.getName(), enabled);
        }
    }

    /** 是否还有房间未达到 minCount（用于放宽门的选择，避免聚集） */
    private boolean anyNeedRoom() {
        for (List<ResourceUtil.RoomEntry> pool : roomPool.values()) {
            for (ResourceUtil.RoomEntry e : pool) {
                if (remainingMin(e.baseName) > 0) return true;
            }
        }
        return false;
    }

    /** 玩家进入房间时按配置刷怪（spawnOnEnter），保证附近有玩家，避免被 despawn */
    public static void spawnMythicForRoom(HimDungeons plugin, Player p) {
        String worldName = p.getWorld().getName();
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        if (inst == null) return;
        com.him.dungeons.util.RoomInstance room = com.him.dungeons.api.DungeonAPI.currentRoom(p);
        if (room == null) return;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (cfg == null || !com.him.dungeons.util.ConfigUtil.isMythicMobsEnabled(cfg)) return;
        if (!com.him.dungeons.util.ConfigUtil.isMythicSpawnOnEnter(cfg)) return;
        java.util.List<Map<?, ?>> rules = com.him.dungeons.util.ConfigUtil.getMythicRoomSpawns(cfg);
        for (Map<?, ?> rule : rules) {
            String rn = rule.get("room") == null ? "" : String.valueOf(rule.get("room"));
            if (!rn.isEmpty() && !rn.equals(room.baseName) && !rn.equals(room.type)
                    && !rn.equals(room.roomType)) continue;
            String mob = rule.get("mob") == null ? "" : String.valueOf(rule.get("mob"));
            if (mob.isEmpty() || "null".equals(mob)) continue;
            int level = toInt(rule.get("level"), 1);
            double chance = toDouble(rule.get("chance"), 1.0);
            if (chance > 1.0) chance /= 100.0;
            if (chance < 1.0 && STATIC_RAND.nextDouble() > chance) continue;
            Location loc = findSafeSpawnStatic(p.getWorld(), room);
            if (loc == null) continue;
            LivingEntity e = com.him.dungeons.util.SoftDependencyUtil.spawnMythicMob(mob, loc, level);
            if (e != null) {
                e.setPersistent(true);
                if (e instanceof org.bukkit.entity.Mob m) m.setRemoveWhenFarAway(false);
                plugin.getLogger().info("[HimDungeons] [Debug] MythicMobs 进入房间刷怪: "
                        + room.baseName + " -> " + mob + " @ " + loc);
            }
        }
    }

    private static final Random STATIC_RAND = new Random();

    private static Location findSafeSpawnStatic(World world, RoomInstance r) {
        Location base = r.anchor.clone().add(0.5, 0.5, 0.5);
        for (int dy = 0; dy <= 6; dy++) {
            Location l = base.clone().add(0, dy, 0);
            if (l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable()) return l;
        }
        return null;
    }

    /** 房间刷怪点：优先配置 spawn，其次锚点；并向上找 2 格空气的安全位置 */
    private Location findSafeSpawn(RoomInstance r) {
        Location base = r.anchor.clone();
        RoomConfig cfg = RoomConfigReader.read(dungeonName, r.baseName);
        if (cfg != null && cfg.spawn != null) {
            Vector rel = cfg.spawn;
            Pos3 relVec = Pos3.at(rel.getX(), rel.getY(), rel.getZ());
            Pos3 rotated = TransformUtil.rotatePos(relVec, r.rotationTimes);
            base = base.clone().add(rotated.getX(), rotated.getY(), rotated.getZ());
        }
        base.add(0.5, 0.5, 0.5);
        for (int dy = 0; dy <= 6; dy++) {
            Location l = base.clone().add(0, dy, 0);
            if (l.getBlock().isPassable()
                    && l.clone().add(0, 1, 0).getBlock().isPassable()) {
                return l;
            }
        }
        return null;
    }

    /** 按配置在房间内生成 MythicMobs 生物（生成阶段） */
    private void spawnMythicRoomMobs() {
        if (!ConfigUtil.isMythicMobsEnabled(instanceConfig)) return;
        List<Map<?, ?>> rules = ConfigUtil.getMythicRoomSpawns(instanceConfig);
        if (rules.isEmpty()) return;
        Map<String, Integer> spawned = new HashMap<>();
        for (RoomInstance r : placedRooms) {
            if (r == null || r.isFallback) continue;
            for (int i = 0; i < rules.size(); i++) {
                Map<?, ?> rule = rules.get(i);
                String room = rule.get("room") == null ? "" : String.valueOf(rule.get("room"));
                if (!room.isEmpty() && !room.equals(r.baseName) && !room.equals(r.type)
                        && !room.equals(r.roomType)) continue;
                String mob = rule.get("mob") == null ? "" : String.valueOf(rule.get("mob"));
                if (mob.isEmpty() || "null".equals(mob)) continue;
                int level = toInt(rule.get("level"), 1);
                double chance = toDouble(rule.get("chance"), 1.0);
                if (chance > 1.0) chance /= 100.0;   // 兼容 0~100 与 0~1 两种写法
                int max = toInt(rule.get("max"), 1);
                String key = r.baseName + "#" + i;
                if (spawned.getOrDefault(key, 0) >= max) continue;
                if (chance < 1.0 && rand.nextDouble() > chance) continue;
                LivingEntity e = null;
                for (int attempt = 0; attempt < 3 && e == null; attempt++) {
                    Location loc = findSafeSpawn(r);
                    if (loc == null) break;
                    // 多只时加随机偏移，避免完全重叠
                    loc = loc.clone().add(rand.nextInt(3) - 1, 0, rand.nextInt(3) - 1);
                    // 确保区块已加载，否则实体可能随未加载区块被丢弃
                    if (!loc.getChunk().isLoaded()) loc.getChunk().load(true);
                    e = com.him.dungeons.util.SoftDependencyUtil.spawnMythicMob(mob, loc, level);
                    if (e != null) {
                        e.setPersistent(true);
                        if (e instanceof org.bukkit.entity.Mob m) m.setRemoveWhenFarAway(false);
                    }
                    if (e == null) {
                        DebugUtil.debug(player, "MythicMobs 生成失败: %s @ %s", mob, loc);
                    }
                }
                if (e != null) {
                    spawned.merge(key, 1, Integer::sum);
                    DebugUtil.debug(player, "MythicMobs 房间刷怪: %s -> %s (level %d) @ %s valid=%s health=%s",
                            r.baseName, mob, level, e.getLocation(),
                            e.isValid(), e instanceof LivingEntity le ? le.getHealth() : "-");
                    if (!e.isValid()) {
                        org.bukkit.Bukkit.getLogger().warning(
                                "[HimDungeons] MythicMobs 生成后立即失效: " + mob + " @ " + e.getLocation());
                    }
                } else if (findSafeSpawn(r) == null) {
                    DebugUtil.debug(player, "MythicMobs 房间 %s 找不到安全刷怪点", r.baseName);
                }
            }
        }
    }

    private void spawnBossEntity(RoomInstance bossRoom, World world) {
        // ★ 目标系统：不要求打 Boss 时保留 Boss 房间，但不生成 Boss 实体
        if (!ConfigUtil.isInstanceRequireBoss(instanceConfig)) {
            DebugUtil.debug(player, "objective.requireBoss=false，跳过 Boss 实体生成");
            return;
        }
        RoomConfig bossCfg = RoomConfigReader.read(dungeonName, bossRoom.baseName);
Location spawnLoc = bossRoom.anchor.clone();
if (bossCfg != null && bossCfg.spawn != null) {
    Vector rel = bossCfg.spawn;
    Pos3 relVec = Pos3.at(rel.getX(), rel.getY(), rel.getZ());
    Pos3 rotated = TransformUtil.rotatePos(relVec, bossRoom.rotationTimes);
    spawnLoc.add(rotated.getX(), rotated.getY(), rotated.getZ());
}
        spawnLoc.add(0.5, 0.5, 0.5);
        DebugUtil.debug(player, "Boss 出生位置: %s", spawnLoc);

        Map<String, String> bossInfo = configApplier.selectBoss();
        String typeName = bossInfo.get("type");
        String nbt = bossInfo.get("nbt");
        DebugUtil.debug(player, "选择的 Boss 类型: %s, NBT: %s", typeName, nbt);

        LivingEntity boss = null;

        // 统一入口：dg edit -> 实例 -> MythicMobs 配置（mythicMobs.enabled / bossMob / bossLevel）
        if (ConfigUtil.isMythicMobsEnabled(instanceConfig)
                && Bukkit.getPluginManager().getPlugin("MythicMobs") != null) {
            String mmName = ConfigUtil.getMythicBossMob(instanceConfig);
            int mmLevel = ConfigUtil.getMythicBossLevel(instanceConfig);
            if (mmName != null && !mmName.isEmpty()) {
                try {
                    boss = SoftDependencyUtil.spawnMythicMob(mmName, spawnLoc, mmLevel);
                    if (boss != null) {
                        boss.setRemoveWhenFarAway(false);
                        if (boss instanceof org.bukkit.entity.Mob) ((org.bukkit.entity.Mob) boss).setPersistent(true);
                        DebugUtil.debug(player, "MythicMobs Boss 生成成功: " + mmName + " (level " + mmLevel + ")");
                    } else {
                        DebugUtil.debug(player, "MythicMobs Boss 返回 null，降级到原版");
                    }
                } catch (Exception e) {
                    DebugUtil.debug(player, "MythicMobs Boss 生成异常: " + e.getMessage());
                }
            } else {
                DebugUtil.debug(player, "mythicMobs.enabled=true 但 bossMob 为空，降级到原版");
            }
        }

        if (boss == null) {
            EntityType type;
            try { type = EntityType.valueOf(typeName.toUpperCase()); }
            catch (IllegalArgumentException e) {
                DebugUtil.debug(player, "无效的 Boss 类型 '%s'，使用 ZOMBIE", typeName);
                type = EntityType.ZOMBIE;
            }
            try { boss = (LivingEntity) world.spawnEntity(spawnLoc, type); }
            catch (Exception e) { DebugUtil.debug(player, "生成 Boss 实体失败: " + e.getMessage()); return; }
            if (boss == null) { DebugUtil.debug(player, "world.spawnEntity 返回 null，Boss 生成失败"); return; }

            double maxHealth = 10000.0;
            if (nbt != null && !nbt.isEmpty()) {
                try {
                    java.util.regex.Pattern p = java.util.regex.Pattern.compile("Health:\\s*([0-9.]+)f?");
                    java.util.regex.Matcher m = p.matcher(nbt);
                    if (m.find()) maxHealth = Double.parseDouble(m.group(1));
                } catch (Exception ignored) {}
            }
            boss.setMaxHealth(maxHealth);
            boss.setHealth(maxHealth);
            boss.setRemoveWhenFarAway(false);
            if (boss instanceof org.bukkit.entity.Mob) ((org.bukkit.entity.Mob) boss).setPersistent(true);
            DebugUtil.debug(player, "Boss 血量设置为 %.1f", maxHealth);
        }

        BossHookContext bhc = new BossHookContext(hookContext, bossRoom, spawnLoc, boss);
        plugin.getHookRegistry().fireBossSpawn(bhc);
        if (bhc.boss == null) {
            DebugUtil.debug(player, "Boss 生成被钩子否决");
            if (boss.isValid()) boss.remove();
            return;
        }
        boss = bhc.boss;

        HimDungeons.BossData data = new HimDungeons.BossData(boss, configApplier, dungeonName,
                world.getName(), spawnLoc, bossRoom);
        plugin.registerBoss(world.getName(), data);
        if (plugin.getBossBarManager() != null) {
            plugin.getBossBarManager().create(world.getName());
            plugin.getBossBarManager().setBossName(world.getName(),
                    typeName == null || typeName.isEmpty() ? "Boss" : typeName);
        }
        if (plugin.getBossPhaseManager() != null) {
            plugin.getBossPhaseManager().initBoss(boss);
        }
DebugUtil.debug(player, "Boss 已注册，当前 dungeonBosses 包含: %s", plugin.dungeonBosses.keySet());
    }

    /** 该房间还差几次才满足 minCount */
    private int remainingMin(String baseName) {
        if (baseName == null) return 0;
        RoomConfig c = RoomConfigReader.read(dungeonName, baseName);
        if (c == null || c.minCount == null) return 0;
        return Math.max(0, c.minCount - placedCounts.getOrDefault(baseName, 0));
    }

    /** minCount 总需求超过 maxRooms 时提升上限，保证流式生成有空间 */
    private void ensureMaxRooms() {
        int sum = 0;
        Set<String> seen = new HashSet<>();
        for (List<ResourceUtil.RoomEntry> pool : roomPool.values()) {
            for (ResourceUtil.RoomEntry e : pool) {
                if (e == null || !seen.add(e.baseName)) continue;
                RoomConfig c = RoomConfigReader.read(dungeonName, e.baseName);
                if (c != null && c.minCount != null) sum += c.minCount;
            }
        }
        minRoomsRequired = sum;
    }

    /** minCount 总需求（ensureMaxRooms 计算，generate 里抬高 maxRooms） */
    private int minRoomsRequired;

    /** 房间数量上限（maxCount）是否还允许生成 */
    private boolean countAllowed(String baseName) {
        if (baseName == null) return true;
        RoomConfig c = RoomConfigReader.read(dungeonName, baseName);
        if (c == null || c.maxCount == null) return true;
        return placedCounts.getOrDefault(baseName, 0) < c.maxCount;
    }

    /** 高度限制：fallback 房间不受限制 */
    private boolean heightAllowed(int y, boolean isFallback) {
        if (isFallback) return true;
        if (minHeightLimit != null && y < minHeightLimit) return false;
        return maxHeightLimit == null || y <= maxHeightLimit;
    }

    /** 校验所有配置了 minCount 的房间是否达标 */
    private boolean validateMinCounts() {
        Set<String> seen = new HashSet<>();
        for (List<ResourceUtil.RoomEntry> pool : roomPool.values()) {
            for (ResourceUtil.RoomEntry e : pool) {
                if (e == null || !seen.add(e.baseName)) continue;
                RoomConfig c = RoomConfigReader.read(dungeonName, e.baseName);
                if (c == null || c.minCount == null) continue;
                int got = placedCounts.getOrDefault(c.baseName, 0);
                if (got < c.minCount) {
                    DebugUtil.debug(player, "房间 %s 生成次数不足: %d < %d",
                            c.baseName, got, c.minCount);
                    return false;
                }
            }
        }
        return true;
    }

    private int countNonFallbackRooms() {
        int count = 0;
        for (RoomInstance room : placedRooms) {
            if (!room.isFallback) count++;
        }
        return count;
    }

    private boolean generateMainPath(int pathMin, int pathMax, int maxRooms) {
        List<PathNode> path = new ArrayList<>();
        path.add(new PathNode(startRoom, new HashSet<>()));
        int pathLength = 1;

        while (pathLength < pathMin && countNonFallbackRooms() < maxRooms) {
            PathNode currentNode = path.get(path.size() - 1);
            RoomInstance currentRoom = currentNode.room;

            RoomInstance next = tryExtend(currentRoom, -1, false, false, false);
            if (next != null && !next.isFallback) {
                placedRooms.add(next);
                fireRoomPlaced(next);
                path.add(new PathNode(next, new HashSet<>()));
                pathLength++;
                DebugUtil.debug(player, "主路径扩展成功，路径长度 %d", pathLength);
            } else {
                if (path.size() <= 1) {
                    DebugUtil.debug(player, "主路径无法回溯（起始房间也无可用门），中断");
                    return false;
                }
                currentNode.tried.addAll(currentRoom.getAvailableDoorIndices());
                RoomInstance removed = placedRooms.remove(placedRooms.size() - 1);
                unrecordDecorations(removed);
                path.remove(path.size() - 1);
                pathLength--;
                DebugUtil.debug(player, "主路径回溯：移除房间 %s，路径长度 %d", removed.roomType, pathLength);
            }
        }

        if (pathLength >= pathMin) {
            for (int i = path.size() - 1; i >= 0; i--) {
                RoomInstance current = path.get(i).room;
                RoomInstance boss = tryExtend(current, -1, true, false, false);
                if (boss != null) {
                    placedRooms.add(boss);
                    fireRoomPlaced(boss);
                    DebugUtil.debug(player, "主路径成功放置 boss，总非fallback房间数 %d", countNonFallbackRooms());
                    return true;
                }
            }
            DebugUtil.debug(player, "主路径所有房间均无法放置 boss");
            return false;
        } else {
            DebugUtil.debug(player, "路径长度 %d 未达到 pathMin %d，且无法继续", pathLength, pathMin);
            return false;
        }
    }

    private void generateBranches(int minRooms, int maxRooms, int maxDepth) {
        int lookahead = ConfigUtil.getInstanceBranchLookahead(instanceConfig);
        if (lookahead > 0) {
            generateBranchesLookahead(minRooms, maxRooms, maxDepth, lookahead);
        } else {
            generateBranchesGreedy(minRooms, maxRooms, maxDepth);
        }
    }

    /**
     * 前瞻分支生成：与旧的贪心 BFS 相比有两点改进：
     * <ol>
     *   <li>深度优先持续生长，迟迟不封门，把空门统一交给 {@link #preMatchEmptyDoors()}
     *       与 {@link #fillAllEmptyDoorsWithFallback()} 处理，相邻空门更容易配对成环；</li>
     *   <li>有限回溯：当刚放置的房间是“死胡同”（后续一扇门都拓展不出，且自己还有多个空门
     *       会造成多次 fallback 封堵）时，撤销它并把父门留空，最多撤销 {@code budget} 次。</li>
     * </ol>
     * 复杂度与旧 BFS 同阶：每个门只尝试扩展一次，回溯受预算限制。
     */
    private void generateBranchesLookahead(int minRooms, int maxRooms, int maxDepth, int budget) {
        List<BranchNode> seeds = new ArrayList<>();
        for (int i = 0; i < placedRooms.size(); i++) {
            RoomInstance room = placedRooms.get(i);
            if (room.isFallback) continue;
            for (int idx : room.getAvailableDoorIndices()) {
                seeds.add(new BranchNode(i, idx, 1));
            }
        }
        Collections.shuffle(seeds, rand);
        BacktrackBudget bb = new BacktrackBudget(budget);
        for (BranchNode seed : seeds) {
            if (countNonFallbackRooms() >= maxRooms) break;
            RoomInstance room = placedRooms.get(seed.roomIndex);
            if (room == null || !room.getAvailableDoorIndices().contains(seed.doorIdx)) continue;
            growBranch(room, seed.doorIdx, 1, maxDepth, maxRooms, minRooms, bb, null);
        }
        DebugUtil.debug(player, "前瞻分支完成，非fallback房间数 %d，剩余回溯预算 %d",
                countNonFallbackRooms(), bb.value);
    }

    /**
     * 从 parent 的 doorIdx 生长一棵分支子树（深度优先 + 有限回溯），返回新增房间数。
     *
     * <p>与旧实现的差异：</p>
     * <ul>
     *   <li>只有“还没到深度上限却一间都长不出来”的房间才算死胡同，避免把
     *       因深度上限而停止的 4 门大厅误判为死胡同而撤销（旧逻辑会导致大房间被优先删掉）；</li>
     *   <li>死胡同会先尝试换一种房型重新生长（{@code exclude} 记录已失败的房型），
     *       预算内仍失败才放弃，把门留给 preMatch/fallback。</li>
     * </ul>
     */
    private int growBranch(RoomInstance parent, int doorIdx, int depth, int maxDepth,
                           int maxRooms, int minRooms, BacktrackBudget bb, Set<String> exclude) {
        if (depth > maxDepth || countNonFallbackRooms() >= maxRooms) return 0;

        branchDepthHint = depth;
        branchMaxDepthHint = maxDepth;
        boolean allowTerminal = depth >= maxDepth - 1;
        terminalRoomHint = allowTerminal;
        terminalRoomOnly = false;
        RoomInstance child;
        try {
            child = tryExtend(parent, doorIdx, false, false, false, exclude);
        } finally {
            branchDepthHint = -1;
            terminalRoomHint = false;
            terminalRoomOnly = false;
        }
        if (child == null || child.isFallback) return 0;

        placedRooms.add(child);
        fireRoomPlaced(child);
        int grown = 1;
        boolean terminalLeaf = allowTerminal && child.doors.size() <= 1;

        List<Integer> childDoors = new ArrayList<>(child.getAvailableDoorIndices());
        Collections.shuffle(childDoors, rand);
        boolean grewAny = false;
        for (int d : childDoors) {
            if (countNonFallbackRooms() >= maxRooms) break;
            if (!child.getAvailableDoorIndices().contains(d)) continue;
            int sub = growBranch(child, d, depth + 1, maxDepth, maxRooms, minRooms, bb, exclude);
            grown += sub;
            if (sub > 0) grewAny = true;
        }

        if (grewAny) return grown;

        if (depth >= maxDepth) {
            if (countNonFallbackRooms() < maxRooms) {
                grown += growTerminalLeaf(child, depth + 1, maxDepth, maxRooms);
            }
            return grown;
        }
        if (terminalLeaf) return grown;

        // 未到深度上限却完全长不出去 → 死胡同。有限回溯：撤销它，换一种房型重试。
        if (bb.value > 0 && !placedRooms.isEmpty()
                && placedRooms.get(placedRooms.size() - 1) == child
                && countNonFallbackRooms() - 1 >= minRooms) {
            bb.value--;
            String deadBase = child.baseName;
            undoBranchRoom(child, parent, doorIdx);
            Set<String> nextExclude = exclude == null ? new HashSet<>() : new HashSet<>(exclude);
            nextExclude.add(deadBase);
            DebugUtil.debug(player, "前瞻回溯：房间 %s 无法继续生长，换房型重试", deadBase);
            return growBranch(parent, doorIdx, depth, maxDepth, maxRooms, minRooms, bb, nextExclude);
        }
        return grown;
    }

    private int growTerminalLeaf(RoomInstance leaf, int depth, int maxDepth, int maxRooms) {
        if (leaf == null || countNonFallbackRooms() >= maxRooms) return 0;
        List<Integer> doors = new ArrayList<>(leaf.getAvailableDoorIndices());
        Collections.shuffle(doors, rand);
        branchDepthHint = depth;
        branchMaxDepthHint = maxDepth;
        terminalRoomHint = true;
        terminalRoomOnly = true;
        try {
            for (int d : doors) {
                if (countNonFallbackRooms() >= maxRooms) break;
                if (!leaf.getAvailableDoorIndices().contains(d)) continue;
                RoomInstance terminal = tryExtend(leaf, d, false, false, false);
                if (terminal != null && !terminal.isFallback) {
                    placedRooms.add(terminal);
                    fireRoomPlaced(terminal);
                    DebugUtil.debug(player, "深度上限叶房追加终端房 %s", terminal.baseName);
                    return 1;
                }
            }
        } finally {
            branchDepthHint = -1;
            terminalRoomHint = false;
            terminalRoomOnly = false;
        }
        return 0;
    }

    /** 撤销一个分支房间（必须是 placedRooms 的最后一个），并释放父门与模板占用。 */
    private void undoBranchRoom(RoomInstance room, RoomInstance parent, int parentDoorIdx) {
        if (!placedRooms.isEmpty() && placedRooms.get(placedRooms.size() - 1) == room) {
            placedRooms.remove(placedRooms.size() - 1);
        }
        parent.unmarkDoor(parentDoorIdx);
        int n = placedCounts.getOrDefault(room.baseName, 0) - 1;
        if (n <= 0) placedCounts.remove(room.baseName);
        else placedCounts.put(room.baseName, n);
        configApplier.unrecordRoomUsed(room.baseName);
        if (!configApplier.isRoomReuseAllowed()) usedRoomBaseNames.remove(room.baseName);
        unrecordDecorations(room);
        lastPlacedBase = null;
    }

    /** 撤销一个房间时，把其装饰从全局计数中扣回 */
    private void unrecordDecorations(RoomInstance room) {
        if (room == null || room.activeDecorations == null) return;
        for (RoomInstance.DecorationInstance di : room.activeDecorations) {
            decoCounts.computeIfPresent(di.countKey, (k, v) -> v <= 1 ? null : v - 1);
        }
    }

    private void generateBranchesGreedy(int minRooms, int maxRooms, int maxDepth) {
        Queue<BranchNode> queue = new LinkedList<>();
        for (int i = 0; i < placedRooms.size(); i++) {
            RoomInstance room = placedRooms.get(i);
            if (room.isFallback) continue;
            for (int idx : room.getAvailableDoorIndices()) {
                queue.offer(new BranchNode(i, idx, 1));
            }
        }

        while (!queue.isEmpty() && countNonFallbackRooms() < maxRooms) {
            if (countNonFallbackRooms() >= minRooms && !hasAnyExtendableNode(queue)) {
                DebugUtil.debug(player, "已达到最小房间数且无剩余可拓展节点，提前结束BFS拓展");
                break;
            }
            BranchNode node = queue.poll();
            if (node.depth >= maxDepth) continue;
            RoomInstance currentRoom = placedRooms.get(node.roomIndex);
            if (!currentRoom.getAvailableDoorIndices().contains(node.doorIdx)) continue;

            branchDepthHint = node.depth;
            branchMaxDepthHint = maxDepth;
            terminalRoomHint = node.depth >= maxDepth - 1;
            terminalRoomOnly = false;
            RoomInstance newRoom;
            try {
                newRoom = tryExtend(currentRoom, node.doorIdx, false, false, false);
            } finally {
                branchDepthHint = -1;
                terminalRoomHint = false;
                terminalRoomOnly = false;
            }
            if (newRoom != null && !newRoom.isFallback) {
                placedRooms.add(newRoom);
                fireRoomPlaced(newRoom);
                int newIdx = placedRooms.size() - 1;
                for (int idx : newRoom.getAvailableDoorIndices()) {
                    queue.offer(new BranchNode(newIdx, idx, node.depth + 1));
                }
                DebugUtil.debug(player, "BFS拓展成功，新普通房间 %s，当前非fallback房间数 %d",
                        newRoom.roomType, countNonFallbackRooms());
            } else {
                RoomInstance fallbackRoom = tryPlaceFallback(currentRoom, node.doorIdx);
                if (fallbackRoom != null) {
                    placedRooms.add(fallbackRoom);
                    fireRoomPlaced(fallbackRoom);
                    DebugUtil.debug(player, "BFS拓展失败，成功放置fallback封堵门 %d", node.doorIdx);
                } else {
                    DebugUtil.debug(player, "拓展失败且无法放置fallback，门 %d", node.doorIdx);
                }
            }
        }
    }

    private boolean hasAnyExtendableNode(Queue<BranchNode> queue) {
        for (BranchNode node : queue) {
            if (node.depth < ConfigUtil.getInstanceDfsMaxDeep(instanceConfig)) {
                RoomInstance currentRoom = placedRooms.get(node.roomIndex);
                if (currentRoom.getAvailableDoorIndices().contains(node.doorIdx)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int fillAllEmptyDoorsWithFallback() {
        int fallbackCount = 0;
        Set<Pos3> usedAnchors = new HashSet<>();

        List<int[]> emptyDoors = new ArrayList<>();
        for (int i = 0; i < placedRooms.size(); i++) {
            RoomInstance room = placedRooms.get(i);
            for (int idx : room.getAvailableDoorIndices()) {
                emptyDoors.add(new int[]{i, idx});
            }
        }

        for (int[] pair : emptyDoors) {
            int roomIdx = pair[0];
            int doorIdx = pair[1];
            RoomInstance room = placedRooms.get(roomIdx);
            if (!room.getAvailableDoorIndices().contains(doorIdx)) continue;

            if (corridorBuilder.isDeadEndFixEnabled()) {
                YamlDoorUtil.DoorAnchor door = room.doors.get(doorIdx);
                Pos3 doorPos = DoorMatcherUtil.toWorldDoorPosition(door, room.anchor, room.rotationTimes);
                String facing = TransformUtil.rotateFacing(door.facing, room.rotationTimes);
                if (corridorBuilder.sealDoor(doorPos, facing, virtualBlocks)) {
                    room.markDoorUsed(doorIdx);
                    sealedDoorCount++;
                    DebugUtil.debug(player, "空门 %d 直接封板成功，坐标 %s", doorIdx, doorPos);
                    continue;
                }
            }

            RoomInstance fb = tryPlaceFallback(room, doorIdx);
            if (fb != null) {
                Pos3 anchor = Pos3.at(fb.anchor.getBlockX(), fb.anchor.getBlockY(), fb.anchor.getBlockZ());
                if (usedAnchors.contains(anchor)) {
                    rollbackFallback(room, doorIdx, fb);
                    DebugUtil.debug(player, "空门 %d 的锚点 %s 已被占用，跳过（门保留）", doorIdx, anchor);
                    continue;
                }
                if (overlapsCorridor(fb.aabb)) {
                    rollbackFallback(room, doorIdx, fb);
                    DebugUtil.debug(player, "空门 %d 的 fallback 与走廊冲突，跳过（门保留）", doorIdx);
                    continue;
                }
                usedAnchors.add(anchor);
                placedRooms.add(fb);
                fireRoomPlaced(fb);
                fallbackCount++;
                DebugUtil.debug(player, "空门 %d fallback封堵成功，锚点 %s，当前fallback总数 %d",
                        doorIdx, anchor, fallbackCount);
            } else {
                DebugUtil.debug(player, "空门 %d fallback封堵失败，但门保留，等待后续重试", doorIdx);
            }
        }
        return fallbackCount;
    }

    private void rollbackFallback(RoomInstance parent, int doorIdx, RoomInstance fb) {
        parent.unmarkDoor(doorIdx);
        if (fb != null) {
            configApplier.unrecordRoomUsed(fb.baseName);
            unrecordDecorations(fb);
        }
    }

    private boolean overlapsCorridor(AABBUtil.AABB aabb) {
        if (aabb == null) return false;
        for (AABBUtil.AABB corridor : corridorFootprints) {
            if (AABBUtil.AABB.overlaps(aabb, corridor)) return true;
        }
        return false;
    }

private RoomInstance tryExtend(RoomInstance currentRoom, int doorIdx,
                               boolean forceBoss, boolean allowFallback, boolean forceFallbackIgnoreCheck) {
    return tryExtend(currentRoom, doorIdx, forceBoss, allowFallback, forceFallbackIgnoreCheck, null);
}

private RoomInstance tryExtend(RoomInstance currentRoom, int doorIdx,
                               boolean forceBoss, boolean allowFallback, boolean forceFallbackIgnoreCheck,
                               Set<String> exclude) {

    if (doorIdx == -1) {
      List<Integer> avail = currentRoom.getAvailableDoorIndices();
      if (avail.isEmpty()) return null;
      Collections.shuffle(avail, rand);
      avail.sort((i1, i2) -> Integer.compare(
      currentRoom.doors.get(i2).weight,
      currentRoom.doors.get(i1).weight));
        for (int idx : avail) {
            RoomInstance result = tryExtend(currentRoom, idx, forceBoss, allowFallback, forceFallbackIgnoreCheck, exclude);
            if (result != null) return result;
        }
        return null;
    }

    YamlDoorUtil.DoorAnchor currentMeta = currentRoom.doors.get(doorIdx);
    Pos3 currentDoorWorld = DoorMatcherUtil.toWorldDoorPosition(
            currentMeta, currentRoom.anchor, currentRoom.rotationTimes);
    String currentFacing = TransformUtil.rotateFacing(currentMeta.facing, currentRoom.rotationTimes);
    String currentDoorType = currentMeta.type != null ? currentMeta.type : "default";

    // ============ fallback 分支 ============
    if (forceFallbackIgnoreCheck && allowFallback) {
        List<ResourceUtil.RoomEntry> fallbackPool = roomPool.get("fallback");
        if (fallbackPool.isEmpty()) {
            DebugUtil.debug(player, "错误：没有 fallback 房间可用！");
            return null;
        }

        String targetFacing = TransformUtil.oppositeFacing(currentFacing);
        if (targetFacing == null) return null;

        List<ResourceUtil.RoomEntry> shuffled = new ArrayList<>(fallbackPool);
        Collections.shuffle(shuffled, rand);

        for (ResourceUtil.RoomEntry entry : shuffled) {
            String fbBase = entry.baseName;
            File schem = ResourceUtil.getRoomSchematicFlat(dungeonName, fbBase);
            if (schem == null) continue;

            RoomConfig fbConfig = RoomConfigReader.read(dungeonName, fbBase);
            if (fbConfig == null || fbConfig.doors.size() != 1) continue;

            Pos3 size = WorldEditUtil.getClipboardSizeAndRelease(schem);
            if (size == null) continue;

            YamlDoorUtil.DoorAnchor candDoor = fbConfig.doors.get(0);

            for (int rot = 0; rot < 4; rot++) {
                String candFacing = TransformUtil.rotateFacing(candDoor.facing, rot);
                if (!candFacing.equals(targetFacing)) continue;

                Pos3 rotatedCandPos = TransformUtil.rotatePos(
                        Pos3.at(candDoor.x, candDoor.y, candDoor.z), rot);

                Vector dirVec = TransformUtil.facingToVector(currentFacing);
                Pos3 dirBlock = Pos3.at(dirVec.getX(), dirVec.getY(), dirVec.getZ());
                Pos3 anchorVec = currentDoorWorld.add(dirBlock).subtract(rotatedCandPos);
                Location candidateAnchor = WorldUtil.toLocation(anchorVec, world);
                if (candidateAnchor == null) continue;

                Pos3 candWorldPos = Pos3.at(
                        candidateAnchor.getX() + rotatedCandPos.getX(),
                        candidateAnchor.getY() + rotatedCandPos.getY(),
                        candidateAnchor.getZ() + rotatedCandPos.getZ());
                if (!DoorMatcherUtil.isMatching(currentDoorWorld, currentFacing, candWorldPos, candFacing)) {
                    continue;
                }

                if (!checkConnect(currentMeta, currentRoom, candDoor, fbConfig)) continue;

                AABBUtil.AABB newAabb = AABBUtil.buildRotated(candidateAnchor, size, rot);
                Pos3 rotatedSize = TransformUtil.rotatePos(size, rot);
                int w = Math.abs(rotatedSize.getX());
                int h = Math.abs(rotatedSize.getY());
                int d = Math.abs(rotatedSize.getZ());
                Pos3 absSize = Pos3.at(w, h, d);

                RoomInstance newRoom = new RoomInstance(
                        "fallback", fbConfig.type, fbBase, candidateAnchor, rot,
                        absSize, newAabb, fbConfig.doors, true);
                rollDecorations(newRoom, fbConfig);
                attachBlockEntities(newRoom, fbConfig);
                currentRoom.markDoorUsed(doorIdx);
                newRoom.markDoorUsed(0);
                configApplier.recordRoomUsed(fbBase);
                return newRoom;
            }
        }
        DebugUtil.debug(player, "无法找到合适的 fallback 封堵门 %d，但保留门未使用", doorIdx);
        return null;
    }

    // ============ 普通 / boss 分支 ============
    List<ResourceUtil.RoomEntry> pool = forceBoss ? roomPool.get("boss") : roomPool.get("normal");
    if (pool.isEmpty()) return null;

    List<String> allBaseNames = pool.stream().map(e -> e.baseName).collect(Collectors.toList());
    List<String> filteredBaseNames = configApplier.filterRoomTemplates(forceBoss ? "boss" : "normal", allBaseNames);
    if (filteredBaseNames != null) {
        Set<String> allowed = new HashSet<>(filteredBaseNames);
        pool = pool.stream().filter(e -> allowed.contains(e.baseName)).collect(Collectors.toList());
    }
    if (pool.isEmpty()) return null;

    // minCount 配额通过“缺口加权随机”分配：
    // 缺口越大权重越高（满足后自然回落），临近预算耗尽时强制只选缺口房间，
    // 并对“上一间同类房间”降权，避免出现 1 间在前、后面连续多间的聚集现象。
    Set<String> tried = new HashSet<>();
    if (exclude != null) tried.addAll(exclude);
    for (int attempt = 0; attempt < 20; attempt++) {
        ResourceUtil.RoomEntry selected = selectRoomEntry(pool, tried);
        if (selected == null) break;
        tried.add(selected.baseName);
        String candidateBaseName = selected.baseName;

        RoomSelectContext rsc = new RoomSelectContext(hookContext, currentRoom, doorIdx,
                forceBoss ? "boss" : "normal", candidateBaseName);
        plugin.getHookRegistry().fireRoomSelect(rsc);
        if (rsc.rejected) continue;
        candidateBaseName = rsc.baseName;
        if (candidateBaseName == null || candidateBaseName.isEmpty()) continue;
        if (!countAllowed(candidateBaseName)) continue;

        if (!configApplier.isRoomReuseAllowed() && usedRoomBaseNames.contains(candidateBaseName)) continue;

        File schematic = ResourceUtil.getRoomSchematicFlat(dungeonName, candidateBaseName);
        if (schematic == null) continue;

        RoomConfig candidateConfig = RoomConfigReader.read(dungeonName, candidateBaseName);
        if (candidateConfig == null) continue;
        List<YamlDoorUtil.DoorAnchor> candidateDoors = candidateConfig.doors;
        if (candidateDoors.isEmpty()) continue;
        if (!forceBoss && candidateDoors.size() < 2
                && !(terminalRoomHint && candidateDoors.size() == 1)) continue;

        Pos3 size = WorldEditUtil.getClipboardSizeAndRelease(schematic);
        if (size == null) continue;

        for (int candIdx = 0; candIdx < candidateDoors.size(); candIdx++) {
            YamlDoorUtil.DoorAnchor candDoor = candidateDoors.get(candIdx);
            String candDoorType = candDoor.type != null ? candDoor.type : "default";

            boolean currentIsFallback = currentRoom.isFallback || currentDoorType.equals("fallback");
            boolean candIsFallback = "fallback".equals(candidateConfig.type) || candDoorType.equals("fallback");
            if (!currentIsFallback && !candIsFallback && !currentDoorType.equals(candDoorType)) continue;

            for (int rot = 0; rot < 4; rot++) {
                Pos3 rotatedCandPos = TransformUtil.rotatePos(
                        Pos3.at(candDoor.x, candDoor.y, candDoor.z), rot);

                Vector dirVec = TransformUtil.facingToVector(currentFacing);
                Pos3 dirBlock = Pos3.at(dirVec.getX(), dirVec.getY(), dirVec.getZ());
                Pos3 anchorVec = currentDoorWorld.add(dirBlock).subtract(rotatedCandPos);
                Location candidateAnchor = WorldUtil.toLocation(anchorVec, world);
                if (candidateAnchor == null) continue;

                Pos3 candWorldPos = Pos3.at(
                        candidateAnchor.getX() + rotatedCandPos.getX(),
                        candidateAnchor.getY() + rotatedCandPos.getY(),
                        candidateAnchor.getZ() + rotatedCandPos.getZ());
                String candFacing = TransformUtil.rotateFacing(candDoor.facing, rot);
                if (!DoorMatcherUtil.isMatching(currentDoorWorld, currentFacing, candWorldPos, candFacing)) continue;

                if (!checkConnect(currentMeta, currentRoom, candDoor, candidateConfig)) continue;

                String roomAId = currentRoom.roomType + "@" + currentRoom.anchor;
                String roomBId = candidateBaseName + "@" + candidateAnchor;
                if (!configApplier.canPairDoors(roomAId, doorIdx, roomBId, candIdx)) continue;

                AABBUtil.AABB newAabb = AABBUtil.buildRotated(candidateAnchor, size, rot);
                Pos3 rotatedSize = TransformUtil.rotatePos(size, rot);
                int w = Math.abs(rotatedSize.getX());
                int h = Math.abs(rotatedSize.getY());
                int d = Math.abs(rotatedSize.getZ());
                Pos3 absSize = Pos3.at(w, h, d);

                if (ConfigUtil.isInstanceAabbEnabled(instanceConfig)) {
                    boolean overlap = false;
                    for (RoomInstance placed : placedRooms) {
                        if (placed.isFallback) continue;
                        if (AABBUtil.AABB.overlaps(newAabb, placed.aabb)) { overlap = true; break; }
                    }
                    if (overlap) continue;
                } else {
                    if (!configApplier.checkForbiddenBlocks(candidateAnchor, rot, size)) continue;
                }

                int disconnectedDistance = ConfigUtil.getInstanceDisconnectedRoomDistance(instanceConfig);
                if (disconnectedDistance > 0) {
                    double minDist = Double.MAX_VALUE;
                    for (RoomInstance placed : placedRooms) {
                        if (placed.isFallback) continue;
                        if (placed == currentRoom) continue;
                        double dist = AABBUtil.AABB.minDistance(newAabb, placed.aabb);
                        if (dist < minDist) minDist = dist;
                    }
                    if (minDist < disconnectedDistance) continue;
                }

                boolean isFallback = "fallback".equals(candidateConfig.type);
                String roomType = isFallback ? "fallback" : (forceBoss ? "boss" : "normal");
                RoomInstance newRoom = new RoomInstance(
                        roomType, candidateConfig.type, candidateBaseName,
                        candidateAnchor, rot, absSize, newAabb, candidateDoors, isFallback);
                rollDecorations(newRoom, candidateConfig);
                attachBlockEntities(newRoom, candidateConfig);
                currentRoom.markDoorUsed(doorIdx);
                newRoom.markDoorUsed(candIdx);
                configApplier.recordRoomUsed(candidateBaseName);
                placedCounts.merge(candidateBaseName, 1, Integer::sum);
                lastPlacedBase = candidateBaseName;
                if (!configApplier.isRoomReuseAllowed()) usedRoomBaseNames.add(candidateBaseName);
                return newRoom;
            }
        }
    }
    return null;
}

    private int computeRequiredRotation(String currentFacing, String candOriginalFacing) {
        String opposite = TransformUtil.oppositeFacing(currentFacing);
        if (opposite == null) return -1;

        for (int rot = 0; rot < 4; rot++) {
            String rotated = TransformUtil.rotateFacing(candOriginalFacing, rot);
            if (rotated.equals(opposite)) {
                return rot;
            }
        }
        return -1;
    }

    private RoomInstance tryPlaceFallback(RoomInstance currentRoom, int doorIdx) {
        return tryExtend(currentRoom, doorIdx, false, true, true);
    }

    private ResourceUtil.RoomEntry selectByWeight(List<ResourceUtil.RoomEntry> pool) {
        int total = pool.stream().mapToInt(e -> e.weight).sum();
        if (total == 0) {
            return pool.get(rand.nextInt(pool.size()));
        }
        int r = rand.nextInt(total);
        int cum = 0;
        for (ResourceUtil.RoomEntry entry : pool) {
            cum += entry.weight;
            if (r < cum) return entry;
        }
        return pool.get(0);
    }

    /**
     * 按“minCount 缺口”加权随机选择一间房。
     *
     * <p>缺口越大权重越高，放满后权重自然回落，因此配额房会分散到整条生成序列，
     * 而不是集中在开头或结尾。当剩余房间预算不足以补齐所有缺口时（forceNeed），
     * 只从仍有缺口的房间中选择，确保 minCount 一定被满足。</p>
     */
    private ResourceUtil.RoomEntry selectRoomEntry(List<ResourceUtil.RoomEntry> pool,
                                                   Set<String> exclude) {
        if (pool == null || pool.isEmpty()) return null;

        int deficit = 0;
        Set<String> seen = new HashSet<>();
        for (ResourceUtil.RoomEntry e : pool) {
            if (e == null || !seen.add(e.baseName)) continue;
            deficit += remainingMin(e.baseName);
        }
        int remainingBudget = Math.max(0, maxRoomsBudget - countNonFallbackRooms());
        boolean forceNeed = deficit > 0 && deficit >= remainingBudget;

        List<ResourceUtil.RoomEntry> candidates = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        int total = 0;
        for (ResourceUtil.RoomEntry e : pool) {
            if (e == null || !countAllowed(e.baseName)) continue;
            if (exclude != null && exclude.contains(e.baseName)) continue;
            int rem = remainingMin(e.baseName);
            if (forceNeed && rem <= 0) continue;
            int w = Math.max(1, e.weight);
            if (rem > 0) w *= 1 + Math.min(rem, 8) * 2;
            if (e.baseName.equals(lastPlacedBase)) w = Math.max(1, w / 4);
            RoomConfig rc = RoomConfigReader.read(dungeonName, e.baseName);
            int doors = (rc == null || rc.doors == null) ? 2 : rc.doors.size();
            if (terminalRoomOnly && doors > 1) continue;
            // 装饰全局最少出现次数缺口：缺口越大越优先选带该装饰的房间
            int decoDeficit = decorationMinDeficit(rc);
            if (decoDeficit > 0) w *= 1 + Math.min(decoDeficit, 4) * 2;
            // 前瞻分支：按深度偏好门数。末端偏好门少的房间（减少封堵），
            // 中前段偏好门多的房间（形成大厅、更容易与相邻门配对成环）。
            if (terminalRoomHint) {
                if (doors <= 1) w *= 4;
                else if (doors == 2) w *= 2;
                else if (doors == 3) w = Math.max(1, w / 2);
                else if (doors >= 4) w = Math.max(1, w / 4);
            } else if (branchDepthHint >= 0) {
                int depthLeft = Math.max(0, branchMaxDepthHint - branchDepthHint);
                if (depthLeft <= 1) {
                    if (doors >= 4) w = Math.max(1, w / 4);
                    else if (doors == 3) w = Math.max(1, w / 2);
                    else if (doors == 2) w *= 2;
                } else {
                    if (doors >= 4) w *= 3;
                    else if (doors == 3) w *= 2;
                    else if (doors <= 1) w = Math.max(1, w / 4);
                }
            }
            candidates.add(e);
            weights.add(w);
            total += w;
        }
        // 强制补缺但候选全被过滤（例如受钩子/连接限制）：退回所有可用房间
        if (candidates.isEmpty()) {
            for (ResourceUtil.RoomEntry e : pool) {
                if (e == null || !countAllowed(e.baseName)) continue;
                if (exclude != null && exclude.contains(e.baseName)) continue;
                if (terminalRoomOnly) {
                    RoomConfig rc = RoomConfigReader.read(dungeonName, e.baseName);
                    if (rc == null || rc.doors == null || rc.doors.size() > 1) continue;
                }
                candidates.add(e);
                weights.add(1);
                total++;
            }
        }
        if (candidates.isEmpty()) return null;

        int r = rand.nextInt(Math.max(1, total));
        int cum = 0;
        for (int i = 0; i < candidates.size(); i++) {
            cum += weights.get(i);
            if (r < cum) return candidates.get(i);
        }
        return candidates.get(candidates.size() - 1);
    }

    private boolean checkConnectivity() {
        if (placedRooms.size() <= 1) return true;
        Map<RoomInstance, List<RoomInstance>> graph = new HashMap<>();
        for (RoomInstance r : placedRooms) graph.put(r, new ArrayList<>());
        for (int i = 0; i < placedRooms.size(); i++) {
            for (int j = i + 1; j < placedRooms.size(); j++) {
                RoomInstance a = placedRooms.get(i);
                RoomInstance b = placedRooms.get(j);
                if (areRoomsConnected(a, b)) {
                    graph.get(a).add(b);
                    graph.get(b).add(a);
                }
            }
        }
        Set<RoomInstance> visited = new HashSet<>();
        Queue<RoomInstance> queue = new LinkedList<>();
        queue.add(placedRooms.get(0));
        visited.add(placedRooms.get(0));
        while (!queue.isEmpty()) {
            RoomInstance cur = queue.poll();
            for (RoomInstance nb : graph.getOrDefault(cur, Collections.emptyList())) {
                if (!visited.contains(nb)) {
                    visited.add(nb);
                    queue.add(nb);
                }
            }
        }
        return visited.size() == placedRooms.size();
    }

    private boolean areRoomsConnected(RoomInstance a, RoomInstance b) {
        for (int idxA : a.usedDoorIndices) {
            for (int idxB : b.usedDoorIndices) {
                YamlDoorUtil.DoorAnchor doorA = a.doors.get(idxA);
                YamlDoorUtil.DoorAnchor doorB = b.doors.get(idxB);
                Pos3 posA = DoorMatcherUtil.toWorldDoorPosition(doorA, a.anchor, a.rotationTimes);
                Pos3 posB = DoorMatcherUtil.toWorldDoorPosition(doorB, b.anchor, b.rotationTimes);
                for (Pos3[] link : corridorLinks) {
                    if ((posA.equals(link[0]) && posB.equals(link[1]))
                            || (posA.equals(link[1]) && posB.equals(link[0]))) {
                        return true;
                    }
                }
                String facingA = TransformUtil.rotateFacing(doorA.facing, a.rotationTimes);
                String facingB = TransformUtil.rotateFacing(doorB.facing, b.rotationTimes);
                if (DoorMatcherUtil.isMatching(posA, facingA, posB, facingB)) {
                    return true;
                }
            }
        }
        return false;
    }

private RoomInstance placeStartRoom() {
    List<ResourceUtil.RoomEntry> starts = roomPool.get("start");
    if (starts.isEmpty()) {
        DebugUtil.debug(player, "没有 inStart=true 的房间");
        return null;
    }
    ResourceUtil.RoomEntry selected = selectByWeight(starts);
    String baseName = selected.baseName;

    File schematic = ResourceUtil.getRoomSchematicFlat(dungeonName, baseName);
    if (schematic == null) {
        DebugUtil.debug(player, "start 房间文件缺失: " + baseName);
        return null;
    }
    Pos3 size = WorldEditUtil.getClipboardSizeAndRelease(schematic);
    if (size == null) return null;

    RoomConfig config = RoomConfigReader.read(dungeonName, baseName);
    if (config.doors.isEmpty()) {
        DebugUtil.debug(player, "start 房间门配置为空: " + baseName);
        return null;
    }

    Location anchor = new Location(world, 0, 64, 0);
    int rotation = 0;
    Pos3 rotatedSize = TransformUtil.rotatePos(size, rotation);
    AABBUtil.AABB aabb = AABBUtil.buildRotated(anchor, size, rotation);
    var room = new RoomInstance("start", config.type, baseName, anchor, rotation,
            rotatedSize, aabb, config.doors ,false);
    rollDecorations(room, config);
    attachBlockEntities(room, config);
    return room;
}

    private CompletableFuture<Void> pasteAllRoomsAsync() {
        if (placedRooms == null || placedRooms.isEmpty())
            return CompletableFuture.completedFuture(null);

        List<AsyncPaster.BatchRequest> requests = new ArrayList<>(placedRooms.size());
        int format = ConfigUtil.getSchematicReadFormat();
        for (RoomInstance room : placedRooms) {
            File schematic = ResourceUtil.getRoomSchematicFlat(dungeonName, room.baseName);
            if (schematic == null) {
                DebugUtil.debug(player, "房间 %s 的 schematic 缺失，跳过粘贴", room.baseName);
                continue;
            }
            requests.add(new AsyncPaster.BatchRequest(
        room.anchor, schematic, room.rotationTimes, format, room, room.activeDecorations, room.activeBlockEntities));
        }
        if (!virtualBlocks.isEmpty()) {
            requests.add(new AsyncPaster.BatchRequest(
                    new Location(world, 0, 0, 0), null, 0, format, null,
                    null, null, new LinkedHashMap<>(virtualBlocks)));
        }
        if (requests.isEmpty()) return CompletableFuture.completedFuture(null);

        CompletableFuture<Void> future = new CompletableFuture<>();
        int totalReq = requests.size();
        java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger(0);

AsyncPaster.pasteBatchAsync(world, requests, (req, schem) -> {
    if (req.tag instanceof RoomInstance room) {
        if (schem != null) {
            configApplier.storeForbiddenBlocksFromSchem(room, schem);
        }
        plugin.getHookRegistry().fireRoomPasted(new RoomContext(hookContext, room));
    }
    int d = done.incrementAndGet();
    int p = 30 + (int) ((double) d / totalReq * 70);
    reportProgress(p);
}, success -> {
            if (success) future.complete(null);
            else future.completeExceptionally(new RuntimeException("批量粘贴失败"));
        });

        return future;
    }

    /** 批量填箱子：按 chunk 分组，减少 getBlockAt/getState 开销 */
    private void fillChestsBatch(List<RoomInstance> rooms) {
        // 1. 收集所有 (chunkKey → List<ChestFill>)
        Map<Long, List<ChestFillData>> byChunk = new HashMap<>();
        for (RoomInstance room : rooms) {
            // ★ 修改点：使用 RoomConfigReader 读取合并后的配置
            com.him.dungeons.generator.RoomConfig config = com.him.dungeons.generator.RoomConfigReader.read(dungeonName, room.baseName);
            if (config == null || config.chests.isEmpty()) continue;
            
            List<Map<String, Object>> chests = config.chests;
            for (Map<String, Object> entry : chests) {
                @SuppressWarnings("unchecked")
                List<Integer> pos = (List<Integer>) entry.get("pos");
                if (pos == null || pos.size() < 3) continue;
                String lootStr = (String) entry.get("loot");
                if (lootStr == null) continue;

                String[] parts = lootStr.split(" ");
                if (parts.length < 2) continue;
                int chance;
                try { chance = Integer.parseInt(parts[0]); } catch (Exception e) { continue; }
                Material mat = Material.getMaterial(parts[1].toUpperCase());
                if (mat == null) continue;
                int amount = (parts.length >= 3) ? Integer.parseInt(parts[2]) : 1;

                Pos3 relPos = Pos3.at(pos.get(0), pos.get(1), pos.get(2));
                Pos3 rotated = TransformUtil.rotatePos(relPos, room.rotationTimes);
                int wx = room.anchor.getBlockX() + rotated.getX();
                int wy = room.anchor.getBlockY() + rotated.getY();
                int wz = room.anchor.getBlockZ() + rotated.getZ();

                long key = ((long) (wx >> 4) << 32) | ((wz >> 4) & 0xFFFFFFFFL);
                byChunk.computeIfAbsent(key, k -> new ArrayList<>())
                        .add(new ChestFillData(room, wx, wy, wz, mat, amount, chance));
            }
        }

        // 2. 按 chunk 批量处理
        for (Map.Entry<Long, List<ChestFillData>> entry : byChunk.entrySet()) {
            long key = entry.getKey();
            int cx = (int) (key >> 32);
            int cz = (int) (long) key;
            org.bukkit.Chunk chunk = world.getChunkAt(cx, cz);   // 已预加载，O(1)

            // 一次性拿 chunk 内所有 tile entity
            Map<Location, Chest> chestsByLoc = new HashMap<>();
            for (org.bukkit.block.BlockState state : chunk.getTileEntities()) {
                if (state instanceof Chest c) {
                    chestsByLoc.put(c.getLocation(), c);
                }
            }

            for (ChestFillData data : entry.getValue()) {
                Location loc = new Location(world, data.wx, data.wy, data.wz);
                Chest chest = chestsByLoc.get(loc);
                if (chest == null) continue;

                ChestFillContext cfc = new ChestFillContext(
                        hookContext, data.room, loc, data.item, data.amount, data.chance);
                plugin.getHookRegistry().fireChestFill(cfc);
                if (cfc.cancelled) continue;
                if (cfc.chance < 100 && (cfc.chance <= 0 || chestRandom.nextInt(100) >= cfc.chance)) continue;

                Inventory inv = chest.getBlockInventory();
                if (inv.firstEmpty() != -1) inv.addItem(new ItemStack(cfc.item, cfc.amount));
            }
        }
    }

    private static class ChestFillData {
        final RoomInstance room;
        final int wx, wy, wz;
        final Material item;
        final int amount, chance;
        ChestFillData(RoomInstance room, int wx, int wy, int wz,
                      Material item, int amount, int chance) {
            this.room = room; this.wx = wx; this.wy = wy; this.wz = wz;
            this.item = item; this.amount = amount; this.chance = chance;
        }
    }
    /**
     * 抽取动态装饰。
     * 按照配置顺序依次判定互斥、依赖和概率，将命中的装饰记录到 RoomInstance 中。
     */
    private void rollDecorations(RoomInstance room, RoomConfig config) {
        if (config.decorations == null || config.decorations.isEmpty()) return;

        Set<String> selected = new HashSet<>();
        Random rng = new Random();

        for (RoomConfig.DecorationConfig deco : config.decorations) {
            // 1. 检查依赖（requires）
            boolean canSelect = true;
            for (String req : deco.requires) {
                if (!selected.contains(req)) { canSelect = false; break; }
            }
            // 2. 检查互斥（conflicts）
            if (canSelect) {
                for (String conf : deco.conflicts) {
                    if (selected.contains(conf)) { canSelect = false; break; }
                }
            }
            if (!canSelect) continue;

            // 全局（整个地牢）出现次数限制：按 structure 键统计
            String key = decorationKey(deco);
            int already = decoCounts.getOrDefault(key, 0);
            if (deco.maxCount != null && already >= deco.maxCount) continue;
            boolean needMin = deco.minCount != null && already < deco.minCount;

            // 3. 概率判定（未达到最少次数时强制选中，优先补齐配额）
            if (!needMin && rng.nextDouble() * 100 > deco.probability) continue;

            selected.add(deco.id);
            File decoFile = ResourceUtil.getDecorationSchematic(dungeonName, deco.structure);
            if (decoFile != null) {
                RoomConfigReader.DecoConfig dc = RoomConfigReader.loadDecoConfig(decoFile);
                int remaining = deco.maxCount != null
                        ? Math.max(0, deco.maxCount - already) : Integer.MAX_VALUE;
                for (Pos3 pos : deco.positions) {
                    if (remaining <= 0) break;
                    room.activeDecorations.add(new RoomInstance.DecorationInstance(
                            decoFile, pos, deco.replace, room.rotationTimes,
                            dc.blockEntities, dc.slimefun, key));
                    decoCounts.merge(key, 1, Integer::sum);
                    remaining--;
                }
            } else {
                plugin.getLogger().warning("[装饰] 找不到结构文件: " + deco.structure);
            }
        }
    }

    /** 装饰全局计数键：优先 structure，其次 id */
    private static String decorationKey(RoomConfig.DecorationConfig deco) {
        if (deco.structure != null && !deco.structure.isEmpty()) return deco.structure;
        return deco.id == null ? "" : deco.id;
    }

    /** 房间配置中尚未满足全局最少出现次数的装饰缺口总数（用于加权选房） */
    private int decorationMinDeficit(RoomConfig config) {
        if (config == null || config.decorations == null || config.decorations.isEmpty()) return 0;
        int deficit = 0;
        for (RoomConfig.DecorationConfig deco : config.decorations) {
            if (deco.minCount == null) continue;
            int missing = deco.minCount - decoCounts.getOrDefault(decorationKey(deco), 0);
            if (missing > 0) deficit += missing;
        }
        return deficit;
    }
    private void attachBlockEntities(RoomInstance room, RoomConfig config) {
        if (config.blockEntities != null && !config.blockEntities.isEmpty()) {
            room.activeBlockEntities.addAll(config.blockEntities);
        }
        if (config.slimefun != null && !config.slimefun.isEmpty()) {
            room.activeSlimefun.addAll(config.slimefun);
            for (RoomConfig.SlimefunPlacement sp : config.slimefun) {
                String b64 = java.util.Base64.getEncoder()
                        .encodeToString((sp.json == null ? "" : sp.json)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                room.activeBlockEntities.add(new RoomConfig.BlockEntityPlacement(
                        sp.x, sp.y, sp.z, b64));
            }
        }
        // 其他插件物品：按 provider.configKey 统一转成 JSON 放置
        if (config.pluginItems != null) {
            for (var e : config.pluginItems.entrySet()) {
                for (Map<String, Object> m : e.getValue()) {
                    try {
                        int x = Integer.parseInt(String.valueOf(m.get("x")));
                        int y = Integer.parseInt(String.valueOf(m.get("y")));
                        int z = Integer.parseInt(String.valueOf(m.get("z")));
                        Object j = m.get("json");
                        String b64 = java.util.Base64.getEncoder()
                                .encodeToString(String.valueOf(j)
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        room.activeBlockEntities.add(new RoomConfig.BlockEntityPlacement(x, y, z, b64));
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }
    private List<String> resolveLootEntries(String lootStr) {
        if (lootStr == null || lootStr.isEmpty()) return Collections.emptyList();
        if (!lootStr.startsWith("@")) return Collections.singletonList(lootStr);

        String[] refParts = lootStr.substring(1).split("\\s+");
        if (refParts.length == 0) return Collections.emptyList();
        String tableName = refParts[0];
        int count = 1;
        if (refParts.length >= 2) {
            try { count = Math.max(1, Integer.parseInt(refParts[1])); } catch (Exception ignored) {}
        }

        List<String> entries = ConfigUtil.getLootTableEntries(instanceConfig, tableName);
        if (entries.isEmpty()) {
            DebugUtil.debug(player, "lootTable '%s' 不存在或为空", tableName);
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            result.add(entries.get(rand.nextInt(entries.size())));
        }
        return result;
    }
    private static class PathNode {
        RoomInstance room;
        Set<Integer> tried;
        PathNode(RoomInstance room, Set<Integer> tried) {
            this.room = room;
            this.tried = tried;
        }
    }

    private static class BranchNode {
        int roomIndex;
        int doorIdx;
        int depth;
        BranchNode(int roomIndex, int doorIdx, int depth) {
            this.roomIndex = roomIndex;
            this.doorIdx = doorIdx;
            this.depth = depth;
        }
    }

    /** 前瞻回溯的剩余预算（可变，递归中共享） */
    private static class BacktrackBudget {
        int value;
        BacktrackBudget(int value) { this.value = value; }
    }

    private static final class OpenDoorRef {
        final RoomInstance room;
        final int doorIdx;
        final Pos3 pos;
        final String facing;
        final String type;

        OpenDoorRef(RoomInstance room, int doorIdx, Pos3 pos, String facing, String type) {
            this.room = room;
            this.doorIdx = doorIdx;
            this.pos = pos;
            this.facing = facing;
            this.type = type;
        }
    }

    private void connectEmptyDoorsWithCorridors() {
        if (corridorBuilder == null || !corridorBuilder.isCorridorEnabled()) return;
        List<OpenDoorRef> refs = new ArrayList<>();
        for (RoomInstance room : placedRooms) {
            if (room == null || room.isFallback) continue;
            for (int idx : room.getAvailableDoorIndices()) {
                YamlDoorUtil.DoorAnchor d = room.doors.get(idx);
                String type = d.type != null ? d.type : "default";
                if ("fallback".equals(type)) continue;
                String facing = TransformUtil.rotateFacing(d.facing, room.rotationTimes);
                if (TransformUtil.facingToVector(facing).lengthSquared() == 0) continue;
                Pos3 pos = DoorMatcherUtil.toWorldDoorPosition(d, room.anchor, room.rotationTimes);
                refs.add(new OpenDoorRef(room, idx, pos, facing, type));
            }
        }
        if (refs.size() < 2) return;

        List<AABBUtil.AABB> blockers = new ArrayList<>();
        for (RoomInstance room : placedRooms) {
            if (room != null && room.aabb != null) blockers.add(room.aabb);
        }
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) {
            OpenDoorRef a = refs.get(i);
            for (int j = i + 1; j < refs.size(); j++) {
                OpenDoorRef b = refs.get(j);
                // 同一房间的两扇门不互相连：否则走廊会贴着本房间地板下方生成，
                // 上方净空被自家地板吃掉，只剩 1 格实际空间（钻不进去）。
                if (a.room == b.room) continue;
                boolean sameType = a.type.equals(b.type);
                if (!sameType && !"default".equals(a.type) && !"default".equals(b.type)) continue;
                pairs.add(new int[]{i, j});
            }
        }
        // 近距优先（含高度差），减少无效长距离尝试
        pairs.sort(java.util.Comparator.comparingInt(p -> {
            Pos3 pa = refs.get(p[0]).pos;
            Pos3 pb = refs.get(p[1]).pos;
            return Math.abs(pa.x - pb.x) + Math.abs(pa.y - pb.y) + Math.abs(pa.z - pb.z);
        }));

        int built = 0;
        for (int[] pair : pairs) {
            OpenDoorRef a = refs.get(pair[0]);
            OpenDoorRef b = refs.get(pair[1]);
            if (!a.room.getAvailableDoorIndices().contains(a.doorIdx)) continue;
            if (!b.room.getAvailableDoorIndices().contains(b.doorIdx)) continue;

            RoomConfig cfgA = RoomConfigReader.read(dungeonName, a.room.baseName);
            RoomConfig cfgB = RoomConfigReader.read(dungeonName, b.room.baseName);
            if (cfgA == null || cfgB == null) continue;
            YamlDoorUtil.DoorAnchor doorA = a.room.doors.get(a.doorIdx);
            YamlDoorUtil.DoorAnchor doorB = b.room.doors.get(b.doorIdx);
            if (!checkConnect(doorA, a.room, doorB, cfgB)) continue;

            List<AABBUtil.AABB> localBlockers = new ArrayList<>(blockers.size());
            for (AABBUtil.AABB bb : blockers) {
                if (bb == a.room.aabb || bb == b.room.aabb) continue;
                localBlockers.add(bb);
            }
            CorridorBuilder.ConnectionPlan plan = corridorBuilder.buildConnection(
                    a.pos, a.facing, b.pos, b.facing,
                    a.room.aabb, b.room.aabb, localBlockers, corridorFootprints);
            if (plan == null) continue;

            String roomAId = a.room.roomType + "@" + a.room.anchor + "#corridor";
            String roomBId = b.room.roomType + "@" + b.room.anchor + "#corridor";
            if (!configApplier.canPairDoors(roomAId, a.doorIdx, roomBId, b.doorIdx)) continue;

            virtualBlocks.putAll(plan.blocks);
            corridorFootprints.addAll(plan.footprints);
            corridorLinks.add(new Pos3[]{a.pos, b.pos});
            a.room.markDoorUsed(a.doorIdx);
            b.room.markDoorUsed(b.doorIdx);
            built++;
            DebugUtil.debug(player, "走廊连接成功：%s 门%d ↔ %s 门%d，方块 %d",
                    a.room.baseName, a.doorIdx, b.room.baseName, b.doorIdx, plan.blocks.size());
        }
        DebugUtil.debug(player, "走廊生成完成：连接 %d 对，累计方块 %d，封板前走廊占用 %d",
                built, virtualBlocks.size(), corridorFootprints.size());
    }

private void preMatchEmptyDoors() {
    List<RoomInstance> nonFallback = new ArrayList<>();
    for (RoomInstance r : placedRooms) if (!r.isFallback) nonFallback.add(r);

    for (int i = 0; i < nonFallback.size(); i++) {
        RoomInstance a = nonFallback.get(i);
        for (int idxA : a.getAvailableDoorIndices()) {
            YamlDoorUtil.DoorAnchor doorA = a.doors.get(idxA);
            Pos3 posA = DoorMatcherUtil.toWorldDoorPosition(doorA, a.anchor, a.rotationTimes);
            String facingA = TransformUtil.rotateFacing(doorA.facing, a.rotationTimes);
            String typeA = doorA.type != null ? doorA.type : "default";
            boolean aIsFallback = typeA.equals("fallback");

            for (int j = i + 1; j < nonFallback.size(); j++) {
                RoomInstance b = nonFallback.get(j);
                for (int idxB : b.getAvailableDoorIndices()) {
                    YamlDoorUtil.DoorAnchor doorB = b.doors.get(idxB);
                    Pos3 posB = DoorMatcherUtil.toWorldDoorPosition(doorB, b.anchor, b.rotationTimes);
                    String facingB = TransformUtil.rotateFacing(doorB.facing, b.rotationTimes);
                    String typeB = doorB.type != null ? doorB.type : "default";
                    boolean bIsFallback = typeB.equals("fallback");

                    if (!aIsFallback && !bIsFallback && !typeA.equals(typeB)) continue;
                    if (!DoorMatcherUtil.isMatching(posA, facingA, posB, facingB)) continue;

                    RoomConfig bConfig = RoomConfigReader.read(dungeonName, b.baseName);
                    if (!checkConnect(doorA, a, doorB, bConfig)) continue;

                    a.markDoorUsed(idxA);
                    b.markDoorUsed(idxB);
                    DebugUtil.debug(player, "预配对成功：%s 门%d ↔ %s 门%d (类型: %s/%s)",
                            a.roomType, idxA, b.roomType, idxB, typeA, typeB);
                    break;
                }
            }
        }
    }
}
/**
 * 倒计时警告 + 超时处理。
 * timeoutAction = forceEnd  ：到点强制结束
 * timeoutAction = extend    ：到点加时 300 秒，再按原 warn 列表倒计时一次
 */
private void scheduleCountdown(String worldName, int totalSeconds,
                               List<Integer> warns, String timeoutAction) {
    Set<Integer> warnSet = new HashSet<>(warns);
    for (int remaining = totalSeconds; remaining >= 0; remaining--) {
        final int r = remaining;
        if (warnSet.contains(r) && r > 0) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                DungeonInstance inst = plugin.dungeonInstances.get(worldName);
                if (inst == null || inst.isFinished) return;
                for (UUID uuid : inst.players) {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p != null && p.isOnline()) {
                        int minutes = r / 60;
                        int seconds = r % 60;
                        String timeStr = minutes > 0
                                ? minutes + ":" + String.format("%02d", seconds)
                                : seconds + "s";
                        MessageUtil.sendMessage(p, "session.countdown", "time", timeStr);
                    }
                }
            }, (long) (totalSeconds - remaining) * 20L);
        }
    }
    // 到点
    Bukkit.getScheduler().runTaskLater(plugin, () -> {
        DungeonInstance inst = plugin.dungeonInstances.get(worldName);
        if (inst == null || inst.isFinished) return;
        if ("extend".equals(timeoutAction)) {
            // 加时 5 分钟，重置倒计时
            for (UUID uuid : inst.players) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) MessageUtil.sendMessage(p, "session.timeout-extended");
            }
            scheduleCountdown(worldName, 300, warns, "forceEnd");
        } else {
            plugin.forceFinishDungeon(inst);
        }
    }, totalSeconds * 20L);
}
    private void fireRoomPlaced(RoomInstance room) {
        plugin.getHookRegistry().fireRoomPlaced(new RoomContext(hookContext, room));
    }
    private void reportProgress(int percent) {
        if (player == null) return;
        int p = Math.max(0, Math.min(100, percent));
        Runnable task = () -> {
            if (!player.isOnline()) return;
            // 把百分比映射到实际格数，100% = 全部格子绿色
            int filled = (int) Math.round(p * PROGRESS_BAR_LENGTH / 100.0);
            StringBuilder bar = new StringBuilder(PROGRESS_BAR_LENGTH * 4);
            for (int i = 0; i < PROGRESS_BAR_LENGTH; i++) {
                bar.append(i < filled ? "§a|" : "§7|");
            }
            String text = bar + " §e" + p + "%";
            player.spigot().sendMessage(
                    net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(text));
        };
        if (Bukkit.isPrimaryThread()) task.run();
        else Bukkit.getScheduler().runTask(plugin, task);
    }

    /** 生成完成后延迟清空 ActionBar */
    private void clearProgressBar() {
        if (player == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            player.spigot().sendMessage(
                    net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(""));
        }, 40L);
    }
    /**
     * 池子预计算：跑完选房 + 门配对 + schem 坐标旋转，但不粘贴到世界。
     *
     * <p>要求：调用前 world 已创建（因为 RoomInstance.anchor 依赖 world）。</p>
     * <p>线程：整个方法必须在主线程调用（内部会调度异步计算），完成后在主线程回调。</p>
     *
     * @param callback 成功返回 PrecomputedDungeon，失败返回 null
     */
    /**
     * 池子预计算：跑完选房 + 门配对 + 方块坐标旋转，但不粘贴。
     *
     * @param existingWorld 已加载的池子世界（由调用方负责创建和卸载）
     * @param callback      成功返回 PrecomputedDungeon，失败返回 null（主线程回调）
     */
    /**
     * 池子预计算：跑完选房 + 门配对 + 方块坐标旋转，但不加载任何世界。
     * 纯数学计算，Location 的 world 字段留 null，后续 relocateRooms 会绑定真实世界。
     */
    public void computeOnly(Consumer<PrecomputedDungeon> callback) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, () -> computeOnly(callback));
            return;
        }

        // 用主世界作为 placeStartRoom 的 world 占位（避免 NPE）
        // 但 anchor 的 world 字段会在 relocateRooms 里被替换，不影响最终结果
        this.world = Bukkit.getWorlds().get(0);
        hookContext = new DungeonContext(dungeonName, player, false, instanceConfig);
        hookContext.world = world;
        hookContext.worldName = "_precompute_";

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
        placedRooms = new ArrayList<>();
        placedCounts.clear();
        decoCounts.clear();
        virtualBlocks.clear();
        corridorLinks.clear();
        corridorFootprints.clear();
        sealedDoorCount = 0;
        lastPlacedBase = null;
        maxRoomsBudget = Integer.MAX_VALUE;
        minHeightLimit = ConfigUtil.getInstanceMinHeight(instanceConfig);
        maxHeightLimit = ConfigUtil.getInstanceMaxHeight(instanceConfig);
        roomPool = new HashMap<>();
        List<ResourceUtil.RoomEntry> allRooms = ResourceUtil.scanRooms(dungeonName);
                roomPool.put("start", allRooms.stream().filter(e -> e.isStart).collect(Collectors.toList()));
                roomPool.put("boss", allRooms.stream().filter(e -> e.isBoss).collect(Collectors.toList()));
                roomPool.put("fallback", allRooms.stream().filter(e -> e.isFallback).collect(Collectors.toList()));
                roomPool.put("normal", allRooms.stream().filter(e -> !e.isStart && !e.isBoss && !e.isFallback).collect(Collectors.toList()));
                ensureMaxRooms();
                configApplier.prepare();

                startRoom = placeStartRoom();
                if (startRoom == null) throw new RuntimeException("无法放置起始房间");
                placedRooms.add(startRoom);

        int maxRooms = ConfigUtil.getInstanceMaxRoomAmount(instanceConfig);
        if (minRoomsRequired > maxRooms) {
            maxRooms = minRoomsRequired;
            DebugUtil.debug(player, "minCount 总需求 %d > maxRooms，已提升 maxRooms", minRoomsRequired);
        }
        maxRoomsBudget = maxRooms;
                int minRooms = ConfigUtil.getInstanceMinRoomAmount(instanceConfig);
                int maxDepth = ConfigUtil.getInstanceDfsMaxDeep(instanceConfig);
                int[] bossRange = ConfigUtil.getInstanceStartToBossRoomAmount(instanceConfig);

                if (!generateMainPath(bossRange[0], bossRange[1], maxRooms))
                    throw new RuntimeException("主路径失败");
                generateBranches(minRooms, maxRooms, maxDepth);
                preMatchEmptyDoors();
                if (corridorBuilder.isCorridorEnabled()) {
                    connectEmptyDoorsWithCorridors();
                }
                fillAllEmptyDoorsWithFallback();

                // 构建 requests（anchor 的 world 是主世界，但没关系，只是占位）
                List<AsyncPaster.BatchRequest> requests = new ArrayList<>();
                int format = ConfigUtil.getSchematicReadFormat();
                for (RoomInstance room : placedRooms) {
                    File schematic = ResourceUtil.getRoomSchematicFlat(dungeonName, room.baseName);
                    if (schematic == null) continue;
                    requests.add(new AsyncPaster.BatchRequest(
        room.anchor, schematic, room.rotationTimes, format, room, room.activeDecorations, room.activeBlockEntities));
                }
                if (!virtualBlocks.isEmpty()) {
                    requests.add(new AsyncPaster.BatchRequest(
                            new Location(world, 0, 0, 0), null, 0, format, null,
                            null, null, new LinkedHashMap<>(virtualBlocks)));
                }

Location spawnLoc = startRoom.anchor.clone();
RoomConfig startCfg = RoomConfigReader.read(dungeonName, startRoom.baseName);
if (startCfg != null && startCfg.spawn != null) {
    Vector rel = startCfg.spawn;
    Pos3 rotated = TransformUtil.rotatePos(
            Pos3.at(rel.getX(), rel.getY(), rel.getZ()), startRoom.rotationTimes);
    spawnLoc.add(rotated.getX(), rotated.getY(), rotated.getZ());
}
                spawnLoc.setX(spawnLoc.getBlockX() + 0.5);
                spawnLoc.setZ(spawnLoc.getBlockZ() + 0.5);
                final Location finalSpawn = spawnLoc;
                final List<RoomInstance> finalRooms = new ArrayList<>(placedRooms);
                AsyncPaster.computeBatchAsync(requests,
                    (req, schem) -> {},
                    blocks -> {
                        PrecomputedDungeon pre = new PrecomputedDungeon(
                                dungeonName, blocks, finalRooms, finalSpawn);
                        Bukkit.getScheduler().runTask(plugin, () -> callback.accept(pre));
                    });
            } catch (Exception e) {
                plugin.getLogger().warning("[预计算] " + dungeonName + " 失败: " + e.getMessage());
                Bukkit.getScheduler().runTask(plugin, () -> callback.accept(null));
            }
        });
    }
    // ==================== 缓存粘贴 ====================

    private void pastePrecomputed(PrecomputedDungeon pre, Consumer<Boolean> callback) {
        long t0 = System.currentTimeMillis();
        try {
            if (!NmsFastPaster.isAvailable()) {
                DebugUtil.debug(player, "NMS 不可用，回退完整生成");
                fallbackFullGenerate(callback);
                return;
            }

            // 重定位 rooms 到新世界
            List<RoomInstance> relocated = relocateRooms(pre.placedRooms, world);
            Location newSpawn = new Location(world,
                    pre.spawnLocation.getX(), pre.spawnLocation.getY(), pre.spawnLocation.getZ(),
                    pre.spawnLocation.getYaw(), pre.spawnLocation.getPitch());

            placedRooms = relocated;
            startRoom = relocated.isEmpty() ? null : relocated.get(0);

            DebugUtil.debug(player, "缓存粘贴开始，方块数 %d，方块实体 %d，房间数 %d",
                    pre.blocks.size(),
                    pre.blockEntities == null ? 0 : pre.blockEntities.size(),
                    relocated.size());
            reportProgress(30);
            DebugUtil.debug(player, "[耗时] 准备阶段 %d ms", System.currentTimeMillis() - t0);

NmsFastPaster.pasteBatch(world, pre.blocks, ok -> {
    if (!ok) {
        DebugUtil.debug(player, "缓存粘贴失败");
        if (callback != null) callback.accept(false);
        return;
    }
// 如果命中世界池，方块实体已经存放在了房间的 activeBlockEntities 中
if (pre.placedRooms != null) {
    for (RoomInstance room : pre.placedRooms) {
        for (RoomConfig.BlockEntityPlacement be : room.activeBlockEntities) {
            Pos3 rel = Pos3.at(be.x, be.y, be.z);
            Pos3 rotated = TransformUtil.rotatePos(rel, room.rotationTimes);
            int wx = room.anchor.getBlockX() + rotated.getX();
            int wy = room.anchor.getBlockY() + rotated.getY();
            int wz = room.anchor.getBlockZ() + rotated.getZ();

            org.bukkit.block.BlockState state = world.getBlockAt(wx, wy, wz).getState();
            try {
                byte[] nbt = java.util.Base64.getDecoder().decode(be.data);
                BlockEntityNbtHelper.deserialize(state, nbt);
            } catch (Exception ignored) {}
            // 插件物品：JSON 数据（Slimefun 等）交给统一 Provider API 放置
            try {
                String json = new String(java.util.Base64.getDecoder().decode(be.data),
                        java.nio.charset.StandardCharsets.UTF_8);
                if (json.trim().startsWith("{")) {
                    com.him.dungeons.provider.ProviderRegistry.placeFromData(
                            world.getBlockAt(wx, wy, wz), json);
                }
            } catch (Exception ignored) {}
        }
        // Slimefun 专用列表：用 API 放置（保留 BlockInfo）
        if (room.activeSlimefun != null && !room.activeSlimefun.isEmpty()) {
            com.him.dungeons.provider.item.SlimefunItemProvider sf =
                    com.him.dungeons.provider.ProviderRegistry.itemProvider()
                            instanceof com.him.dungeons.provider.item.SlimefunItemProvider s ? s : null;
            if (sf != null && sf.isAvailable()) {
                for (RoomConfig.SlimefunPlacement sp : room.activeSlimefun) {
                    Pos3 rel = Pos3.at(sp.x, sp.y, sp.z);
                    Pos3 rotated = TransformUtil.rotatePos(rel, room.rotationTimes);
                    int wx = room.anchor.getBlockX() + rotated.getX();
                    int wy = room.anchor.getBlockY() + rotated.getY();
                    int wz = room.anchor.getBlockZ() + rotated.getZ();
                    sf.placeFromJson(world.getBlockAt(wx, wy, wz), sp.json);
                }
            }
        }
    }
}

    // ★ 检查是否需要重载世界来修复光照
    if (world.hasMetadata("dungeon_need_reload_for_light")) {
        world.removeMetadata("dungeon_need_reload_for_light", plugin);
        reloadWorldForLightFix(pre, callback);   // 新方法，见下
        return;
    }

    // 缓存路径同样要刷怪 / 应用世界开关
    spawnMythicRoomMobs();
    applySlimefunWorldSetting();
    applyMythicWorldSetting();

    reportProgress(100);
    Bukkit.getScheduler().runTask(plugin, () ->
            finishFromPrecomputed(relocateRooms(pre.placedRooms, world),
                    newSpawnLocation(pre, world), callback, world));
});
        } catch (Exception e) {
            DebugUtil.debug(player, "缓存粘贴异常: %s，回退完整生成", e.getMessage());
            fallbackFullGenerate(callback);
        }
    }
/** 根据预计算出生点数值，重新绑定到指定世界 */
private static Location newSpawnLocation(PrecomputedDungeon pre, World targetWorld) {
    Location src = pre.spawnLocation;
    return new Location(targetWorld,
            src.getX(), src.getY(), src.getZ(),
            src.getYaw(), src.getPitch());
}
private void reloadWorldForLightFix(PrecomputedDungeon pre, Consumer<Boolean> callback) {
    String worldName = world.getName();
    DebugUtil.debug(player, "光照修复需要重载世界: %s", worldName);

    // 1. 保存并卸载
    world.save();
    if (!Bukkit.unloadWorld(world, true)) {
        DebugUtil.debug(player, "世界卸载失败，放弃重载");
        if (callback != null) callback.accept(false);
        return;
    }

    // 2. 用现有工具重新加载
    World reloaded = WorldUtil.loadFromFolder(worldName);
    if (reloaded == null) {
        DebugUtil.debug(player, "世界重载失败");
        if (callback != null) callback.accept(false);
        return;
    }

    // 3. 重新绑定房间到新世界
    List<RoomInstance> relocated = relocateRooms(pre.placedRooms, reloaded);
    Location newSpawn = new Location(reloaded,
            pre.spawnLocation.getX(), pre.spawnLocation.getY(), pre.spawnLocation.getZ(),
            pre.spawnLocation.getYaw(), pre.spawnLocation.getPitch());

    // 4. 重载后的世界光照数据由服务端在 chunk 加载时自然重建
    DebugUtil.debug(player, "世界重载完成，进入 finishFromPrecomputed");
    finishFromPrecomputed(relocated, newSpawn, callback, reloaded);
}
    private void fallbackFullGenerate(Consumer<Boolean> callback) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                boolean success = generateAsync();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (callback != null) callback.accept(success);
                });
            } catch (Exception e) {
                e.printStackTrace();
                DebugUtil.debug(player, "回退生成异常: %s", e.getMessage());
                clearProgressBar();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (world != null) WorldUtil.deleteWorldAndRelease(world);
                    if (callback != null) callback.accept(false);
                });
            }
        });
    }

private List<RoomInstance> relocateRooms(List<RoomInstance> original, World newWorld) {
    List<RoomInstance> result = new ArrayList<>(original.size());
    for (RoomInstance r : original) {
        Location newAnchor = new Location(newWorld,
                r.anchor.getX(), r.anchor.getY(), r.anchor.getZ(),
                r.anchor.getYaw(), r.anchor.getPitch());
        RoomInstance copy = new RoomInstance(
                r.roomType, r.type, r.baseName, newAnchor, r.rotationTimes,
                r.size, r.aabb, r.doors, r.isFallback);
        for (int idx : r.usedDoorIndices) copy.markDoorUsed(idx);
        copy.activeBlockEntities.addAll(r.activeBlockEntities);
        copy.activeDecorations.addAll(r.activeDecorations);
        result.add(copy);
    }
    return result;
}

    private void finishFromPrecomputed(List<RoomInstance> rooms, Location spawn,
                                        Consumer<Boolean> callback, World targetWorld) {
        this.world = targetWorld;
        long a = System.currentTimeMillis();
        try {
            // 注册新的 applier（预计算阶段的 applier 状态已失效）
            plugin.registerConfigApplier(targetWorld.getName(), configApplier);

            HimDungeons.DungeonInstance instance = new HimDungeons.DungeonInstance(
                    dungeonName, targetWorld.getName(), spawn);
            instance.placedRooms = new ArrayList<>(rooms);
            instance.deepCloneActive = ConfigUtil.isInstanceDeepCloneInventory(instanceConfig);
            instance.hookContext = hookContext;

            plugin.dungeonInstances.put(targetWorld.getName(), instance);
            if (plugin.getObjectiveService() != null) {
                plugin.getObjectiveService().reset(targetWorld.getName());
                plugin.getObjectiveService().recordTargets(instance);
            }
            if (!testMode) plugin.dungeonNameToWorld.put(dungeonName, targetWorld.getName());
            plugin.registerDungeonWorld(targetWorld.getName(), dungeonName);
            plugin.setWorldPrefix(targetWorld.getName(), ConfigUtil.getInstanceMsgPrefix(instanceConfig));
            hookContext.spawnLocation = spawn;
            if (!testMode) plugin.runDungeonScripts(dungeonName, targetWorld.getName());

            plugin.getHookRegistry().fireDungeonReady(hookContext);
        long b = System.currentTimeMillis();
        DebugUtil.debug(player, "[耗时] 注册实例 %d ms", b - a);
            if (player != null && !plugin.getSessionService().enter(player, instance)) {
                MessageUtil.sendError(player, "dungeon.enter-denied");
                plugin.forceFinishDungeon(instance);
                if (callback != null) callback.accept(false);
                return;
            }
        long c = System.currentTimeMillis();
        DebugUtil.debug(player, "[耗时] 玩家进入 %d ms", c - b);
            // 填箱子
            fillChestsBatch(rooms);
        long d = System.currentTimeMillis();
        DebugUtil.debug(player, "[耗时] 填箱子 %d ms（%d 房间）", d - c, rooms.size());
            // Boss
            RoomInstance bossRoom = null;
            for (RoomInstance r : rooms) {
                if (r.roomType.toLowerCase().startsWith("boss")) { bossRoom = r; break; }
            }
            if (bossRoom != null) {
                instance.bossRoomLocation = centerOfRoom(bossRoom, world);
                spawnBossEntity(bossRoom, world);
            }
        long e = System.currentTimeMillis();
        DebugUtil.debug(player, "[耗时] 生成 Boss %d ms", e - d);
            // 倒计时
            int timeSeconds = ConfigUtil.getInstanceTime(instanceConfig);
            if (timeSeconds > 0) {
                List<Integer> warns = ConfigUtil.getInstanceCountdownWarn(instanceConfig);
                String action = ConfigUtil.getInstanceTimeoutAction(instanceConfig);
                scheduleCountdown(world.getName(), timeSeconds, warns, action);
            }

if (player != null) {
    int nonFallback = 0, fallback = 0;
    for (RoomInstance r : rooms) {
        if (r.isFallback) fallback++;
        else nonFallback++;
    }
    MessageUtil.sendMessage(player, "dungeon.generated",
            "dungeon", dungeonName, "rooms", nonFallback, "fallback", fallback);
}
            if (callback != null) callback.accept(true);
        } catch (Exception e) {
            DebugUtil.debug(player, "finishFromPrecomputed 异常: %s", e.getMessage());
            e.printStackTrace();
            if (world != null) WorldUtil.deleteWorldAndRelease(world);
            if (callback != null) callback.accept(false);
        }
    }
}