package com.him.dungeons.service;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.api.DungeonAPI;
import com.him.dungeons.api.event.DungeonObjectiveConditionEvent;
import com.him.dungeons.generator.ConfigApplier;
import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.util.Pos3;
import com.him.dungeons.util.TransformUtil;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import com.him.dungeons.util.ObjectiveConfig;
import com.him.dungeons.util.RoomInstance;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.util.Vector;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
    import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;import java.util.Map;
    import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 地牢目标（Objective）运行时服务。
 *
 * <p>支持 7 类条件：破坏 / 放置 / 交互 / 实体交互 / 回到出生点 / 背包物品 / 方块状态变化。
 * 每次事件<b>只推进一条</b>条件；{@code order=SEQUENTIAL} 时必须按列表顺序完成，
 * {@code ANY} 时任意顺序。条件满足后若玩家不在指定房间/房间类型，会挂起等待，
 * 直到玩家进入对应房间再结算（避免完成后地牢不结束）。</p>
 */
public final class ObjectiveService implements Listener {

    private final HimDungeons plugin;
    /** worldName → 条件序号 → 已完成次数 */
    private final Map<String, Map<Integer, Integer>> progress = new ConcurrentHashMap<>();
    /** worldName → 条件序号 → 本次需要的次数（min~max 随机，运行期固定） */
    private final Map<String, Map<Integer, Integer>> required = new ConcurrentHashMap<>();
    private final Map<String, Integer> cursor = new ConcurrentHashMap<>();
    private final Map<String, BossBar> bars = new ConcurrentHashMap<>();
    private final Set<String> pendingRoom = ConcurrentHashMap.newKeySet();
    private final Set<String> started = ConcurrentHashMap.newKeySet();
    /** 方块状态监听：位置 → 最近一次 BlockData 字符串（用于捕获红石/调试棒等直接改状态） */
    private final Map<String, org.bukkit.block.Block> watched = new ConcurrentHashMap<>();
    private final Map<String, String> lastState = new ConcurrentHashMap<>();

    public ObjectiveService(HimDungeons plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        // 10 tick 扫描一次已关注的方块，兜底捕获不触发物理事件的修改（如调试棒）
        Bukkit.getScheduler().runTaskTimer(plugin, this::scanWatched, 10L, 10L);
    }

    private static String keyOf(org.bukkit.block.Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    private void watch(org.bukkit.block.Block b) {
        String k = keyOf(b);
        watched.put(k, b);
        String now = b.getBlockData().getAsString();
        String prev = lastState.put(k, now);
        if (prev != null && !prev.equals(now)) {
            notifyBlockStateInWorld(b.getWorld().getName(), prev, now);
        }
    }

    private void scanWatched() {
        if (watched.isEmpty()) return;
        for (Map.Entry<String, org.bukkit.block.Block> en : watched.entrySet()) {
            org.bukkit.block.Block b = en.getValue();
            String now = b.getBlockData().getAsString();
            String prev = lastState.put(en.getKey(), now);
            if (prev != null && !prev.equals(now)) {
                notifyBlockStateInWorld(b.getWorld().getName(), prev, now);
            }
        }
        if (watched.size() > 50000) {
            watched.clear();
            lastState.clear();
        }
    }

    /** 该世界 BLOCK_STATE 条件的目标材质集合（缓存，reset 时清理） */
    private final Map<String, Set<Material>> targetMats = new ConcurrentHashMap<>();

    private Set<Material> targetMaterials(String world) {
        return targetMats.computeIfAbsent(world, w -> {
            HimDungeons.DungeonInstance inst = plugin.dungeonInstances.get(w);
            if (inst == null) return Set.of();
            FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
            if (!ObjectiveConfig.isEffective(cfg)) return Set.of();
            Set<Material> s = new HashSet<>();
            for (ObjectiveConfig.Condition c : ObjectiveConfig.conditions(cfg)) {
                if (c.type == ObjectiveConfig.Type.BLOCK_STATE && c.material != null) s.add(c.material);
            }
            return s;
        });
    }

    /**
     * 生成时记录目标位置，避免运行时反复扫描世界。
     *
     * <p>只记录“可定位”的条件：BLOCK_STATE（扫描房间范围内处于 fromState 的方块）
     * 与 RETURN_SPAWN（出生点）。其余条件（破坏/放置/背包/实体等）没有固定坐标，
     * 保持为空，导航相关功能会自动跳过。</p>
     */
    public void recordTargets(HimDungeons.DungeonInstance inst) {
        if (inst == null) return;
        inst.objectiveTargets.clear();
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        for (int i = 0; i < conditions.size(); i++) inst.objectiveTargets.add(new ArrayList<>());
        if (conditions.isEmpty() || !ObjectiveConfig.isEffective(cfg)) return;
        if (!navTargetsNeeded(cfg)) return;

        org.bukkit.World world = Bukkit.getWorld(inst.worldName);
        if (world == null || inst.placedRooms == null) return;

        long budget = 3_000_000L; // 扫描预算，防止超大房间导致长时间卡主线程
        for (int ci = 0; ci < conditions.size() && budget > 0; ci++) {
            ObjectiveConfig.Condition c = conditions.get(ci);
            List<Location> out = inst.objectiveTargets.get(ci);
            if (c.type == ObjectiveConfig.Type.RETURN_SPAWN) {
                if (inst.spawnLocation != null) out.add(inst.spawnLocation.clone());
                continue;
            }
            if (c.type != ObjectiveConfig.Type.BLOCK_STATE) continue;

            String want = normalizeState(c.fromState);
            Material mat = c.material;
            if (mat == null && want != null) mat = materialOfState(want);
            if (mat == null || want == null) continue;

            Set<String> seen = new HashSet<>();
            for (RoomInstance r : inst.placedRooms) {
                if (budget <= 0) break;
                com.him.dungeons.util.AABBUtil.AABB aabb = r.aabb;
                int x0 = (int) Math.floor(aabb.minX), x1 = (int) Math.ceil(aabb.maxX);
                int y0 = (int) Math.floor(aabb.minY), y1 = (int) Math.ceil(aabb.maxY);
                int z0 = (int) Math.floor(aabb.minZ), z1 = (int) Math.ceil(aabb.maxZ);
                for (int x = x0; x <= x1 && budget > 0; x++) {
                    for (int y = y0; y <= y1 && budget > 0; y++) {
                        for (int z = z0; z <= z1 && budget > 0; z++) {
                            budget--;
                            org.bukkit.block.Block b = world.getBlockAt(x, y, z);
                            if (b.getType() != mat) continue;
                            if (!normalizeState(b.getBlockData().getAsString()).equals(want)) continue;
                            String k = x + ":" + y + ":" + z;
                            if (seen.add(k)) out.add(new Location(world, x + 0.5, y + 0.5, z + 0.5));
                        }
                    }
                }
            }
        }
    }

    /** 只有开启“目标距离 / 目标指南针”时才需要记录/扫描目标位置 */
    private static boolean navTargetsNeeded(FileConfiguration cfg) {
        if (cfg == null) return false;
        return com.him.dungeons.util.ConfigUtil.isInstanceActionBarObjectiveDistance(cfg)
                || com.him.dungeons.util.ConfigUtil.isInstanceCompassToObjective(cfg);
    }

    /**
     * 预计算目标位置（池子异步阶段调用，纯数据、不访问 World）。
     *
     * <p>直接从预计算方块列表里筛选符合条件的方块坐标，避免玩家进本时在主线程扫描世界。</p>
     */
    public List<List<int[]>> computeTargetBlocks(String dungeonName,
                                                 List<com.him.dungeons.schematic.AsyncPaster.PlacedBlockPublic> blocks,
                                                 Location spawn) {
        List<List<int[]>> out = new ArrayList<>();
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(dungeonName);
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        for (int i = 0; i < conditions.size(); i++) out.add(new ArrayList<>());
        if (conditions.isEmpty() || !ObjectiveConfig.isEffective(cfg)) return out;

        for (int ci = 0; ci < conditions.size(); ci++) {
            ObjectiveConfig.Condition c = conditions.get(ci);
            List<int[]> list = out.get(ci);
            if (c.type == ObjectiveConfig.Type.RETURN_SPAWN) {
                if (spawn != null) {
                    list.add(new int[]{spawn.getBlockX(), spawn.getBlockY(), spawn.getBlockZ()});
                }
                continue;
            }
            if (c.type != ObjectiveConfig.Type.BLOCK_STATE) continue;
            String want = normalizeState(c.fromState);
            Material mat = c.material;
            if (mat == null && want != null) mat = materialOfState(want);
            if (mat == null || want == null || blocks == null) continue;

            Set<String> seen = new HashSet<>();
            for (com.him.dungeons.schematic.AsyncPaster.PlacedBlockPublic bp : blocks) {
                if (bp.data == null || bp.data.getMaterial() != mat) continue;
                if (!normalizeState(bp.data.getAsString()).equals(want)) continue;
                if (seen.add(bp.x + ":" + bp.y + ":" + bp.z)) {
                    list.add(new int[]{bp.x, bp.y, bp.z});
                }
            }
        }
        return out;
    }

    /** 应用预计算目标位置到实例（池子路径，不再扫描世界） */
    public void applyPrecomputedTargets(HimDungeons.DungeonInstance inst,
                                        List<List<int[]>> pre, org.bukkit.World world) {
        if (inst == null) return;
        inst.objectiveTargets.clear();
        if (pre == null) {
            recordTargets(inst);
            return;
        }
        for (List<int[]> coords : pre) {
            List<Location> list = new ArrayList<>();
            if (world != null && coords != null) {
                for (int[] p : coords) {
                    list.add(new Location(world, p[0] + 0.5, p[1] + 0.5, p[2] + 0.5));
                }
            }
            inst.objectiveTargets.add(list);
        }
    }

    /** 当前应前往的目标位置（无候选则 null） */
    public Location nextTargetLocation(HimDungeons.DungeonInstance inst, Player p) {
        if (inst == null || p == null) return null;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) return null;
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty() || inst.objectiveTargets.isEmpty()) return null;

        int idx = currentIndex(inst.worldName, cfg,
                progress.getOrDefault(inst.worldName, Map.of()), conditions);
        if (idx < 0 || idx >= conditions.size()) return null;
        ObjectiveConfig.Condition cond = conditions.get(idx);
        if (cond.type == ObjectiveConfig.Type.BOSS) {
            Location live = bossLocationFor(inst, idx);
            if (live != null) return live;
        }
        if (idx >= inst.objectiveTargets.size()) return null;
        List<Location> list = inst.objectiveTargets.get(idx);
        if (list == null || list.isEmpty()) return null;
        String wantState = cond.type == ObjectiveConfig.Type.BLOCK_STATE
                ? normalizeState(cond.fromState) : null;
        Location best = null;
        double bestDist = Double.MAX_VALUE;
        for (Location l : list) {
            if (l == null || l.getWorld() == null || !l.getWorld().equals(p.getWorld())) continue;
            if (wantState != null && l.isWorldLoaded()) {
                org.bukkit.block.Block b = l.getBlock();
                if (!normalizeState(b.getBlockData().getAsString()).equals(wantState)) continue;
            }
            double d = l.distanceSquared(p.getLocation());
            if (d < bestDist) { bestDist = d; best = l; }
        }
        return best;
    }

    private static String normalizeState(String s) {
        if (s == null) return null;
        String v = s.trim();
        if (v.startsWith("minecraft:")) v = v.substring("minecraft:".length());
        return v;
    }

    private static Material materialOfState(String state) {
        if (state == null) return null;
        int idx = state.indexOf('[');
        String name = idx >= 0 ? state.substring(0, idx) : state;
        try {
            return Material.matchMaterial(name);
        } catch (Exception e) {
            return null;
        }
    }

    /** 物理事件：关注目标材质方块的状态变化（红石灯 / 铜灯 / 活塞等） */    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPhysics(org.bukkit.event.block.BlockPhysicsEvent e) {
        org.bukkit.block.Block b = e.getBlock();
        String world = b.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        if (!targetMaterials(world).contains(b.getType())) return;
        watch(b);
    }

    /** 实例开始时启动目标总线并生成当前激活的 BOSS，随后刷新 BossBar */
    public void startInstance(HimDungeons.DungeonInstance inst) {
        if (inst == null) return;
        String worldName = inst.worldName;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) {
            updateBar(worldName);
            return;
        }
        started.add(worldName);
        spawnActiveBosses(inst);
        updateBar(worldName);
    }

    /** Boss 死亡后推进对应目标条件，并按需生成后续 Boss */
    public void onBossDefeated(HimDungeons.DungeonInstance inst, int objectiveIndex, Player killer) {
        if (inst == null) return;
        String world = inst.worldName;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) return;
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty()) return;
        int idx = objectiveIndex;
        if (idx < 0 || idx >= conditions.size()
                || conditions.get(idx).type != ObjectiveConfig.Type.BOSS) {
            idx = findActiveBossCondition(world, cfg, conditions);
            if (idx < 0) return;
        }
        Player p = killer != null && killer.isOnline() ? killer : firstOnlinePlayer(inst);
        advance(p, world, inst, cfg, conditions, idx, "BOSS");
    }

    private int findActiveBossCondition(String world, FileConfiguration cfg,
                                        List<ObjectiveConfig.Condition> conditions) {
        Map<Integer, Integer> d = progress.getOrDefault(world, Map.of());
        Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
        ObjectiveConfig.Order order = ObjectiveConfig.order(cfg);
        if (order == ObjectiveConfig.Order.SEQUENTIAL) {
            int cursorIdx = cursor.getOrDefault(world, 0);
            if (cursorIdx >= 0 && cursorIdx < conditions.size()
                    && conditions.get(cursorIdx).type == ObjectiveConfig.Type.BOSS
                    && !isDone(d, need, conditions, cursorIdx)) return cursorIdx;
            return -1;
        }
        for (int i = 0; i < conditions.size(); i++) {
            if (conditions.get(i).type == ObjectiveConfig.Type.BOSS
                    && !isDone(d, need, conditions, i)) return i;
        }
        return -1;
    }

    private boolean isDone(Map<Integer, Integer> d, Map<Integer, Integer> need,
                           List<ObjectiveConfig.Condition> conditions, int i) {
        int req = Math.max(1, need.getOrDefault(i, conditions.get(i).count));
        return d.getOrDefault(i, 0) >= req;
    }

    private Player firstOnlinePlayer(HimDungeons.DungeonInstance inst) {
        for (UUID id : inst.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) return p;
        }
        return null;
    }

    private Location bossLocationFor(HimDungeons.DungeonInstance inst, int idx) {
        for (HimDungeons.BossData d : plugin.bossesByEntity.values()) {
            if (d == null || d.entity == null || !inst.worldName.equals(d.worldName)) continue;
            if (d.objectiveIndex != idx) continue;
            if (!d.entity.isValid() || d.entity.isDead()) continue;
            return d.entity.getLocation();
        }
        return null;
    }

    /** 为当前尚未完成的 Boss 条件生成 Boss 实体 */
    private void spawnActiveBosses(HimDungeons.DungeonInstance inst) {
        if (inst == null) return;
        String world = inst.worldName;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) return;
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty()) return;
        Map<Integer, Integer> d = progress.getOrDefault(world, Map.of());
        Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
        ObjectiveConfig.Order order = ObjectiveConfig.order(cfg);
        for (int i = 0; i < conditions.size(); i++) {
            ObjectiveConfig.Condition c = conditions.get(i);
            if (c.type != ObjectiveConfig.Type.BOSS) continue;
            if (isDone(d, need, conditions, i)) continue;
            if (order == ObjectiveConfig.Order.SEQUENTIAL
                    && i != cursor.getOrDefault(world, 0)) continue;
            if (bossLocationFor(inst, i) != null) continue;
            spawnBossForCondition(inst, cfg, conditions, i);
        }
    }

    private void spawnBossForCondition(HimDungeons.DungeonInstance inst, FileConfiguration cfg,
                                       List<ObjectiveConfig.Condition> conditions, int index) {
        ObjectiveConfig.Condition c = conditions.get(index);
        World world = Bukkit.getWorld(inst.worldName);
        if (world == null || inst.placedRooms == null || inst.placedRooms.isEmpty()) return;

        RoomInstance room = null;
        if ("player".equalsIgnoreCase(c.spawnRoom)) {
            for (UUID id : inst.players) {
                Player pl = Bukkit.getPlayer(id);
                if (pl == null || !pl.isOnline()) continue;
                if (!inst.worldName.equals(pl.getWorld().getName())) continue;
                room = DungeonAPI.currentRoom(pl);
                if (room != null) break;
            }
        }
        if (room == null) room = findBossRoom(inst);
        if (room == null) {
            for (RoomInstance r : inst.placedRooms) {
                if (r != null && !r.isFallback) { room = r; break; }
            }
        }
        if (room == null) room = inst.placedRooms.get(0);
        if (room == null) return;

        Location spawnLoc = room.anchor.clone();
        RoomConfig rc = RoomConfigReader.read(inst.dungeonName, room.baseName);
        if (rc != null && rc.spawn != null) {
            Vector rel = rc.spawn;
            Pos3 relVec = Pos3.at(rel.getX(), rel.getY(), rel.getZ());
            Pos3 rotated = TransformUtil.rotatePos(relVec, room.rotationTimes);
            spawnLoc.add(rotated.getX(), rotated.getY(), rotated.getZ());
        }
        spawnLoc.add(0.5, 0.5, 0.5);

        ConfigApplier applier = plugin.configAppliers.get(inst.worldName);
        String typeName = "Boss";
        String nbt = null;
        if (applier != null) {
            Map<String, String> bossInfo = applier.selectBoss();
            typeName = bossInfo.get("type");
            nbt = bossInfo.get("nbt");
        }

        LivingEntity boss = null;
        if (com.him.dungeons.util.ConfigUtil.isMythicMobsEnabled(cfg)
                && Bukkit.getPluginManager().getPlugin("MythicMobs") != null) {
            String mmName = com.him.dungeons.util.ConfigUtil.getMythicBossMob(cfg);
            int mmLevel = com.him.dungeons.util.ConfigUtil.getMythicBossLevel(cfg);
            if (mmName != null && !mmName.isEmpty()) {
                try {
                    boss = com.him.dungeons.util.SoftDependencyUtil.spawnMythicMob(
                            mmName, spawnLoc, mmLevel);
                    if (boss != null) {
                        boss.setRemoveWhenFarAway(false);
                        if (boss instanceof org.bukkit.entity.Mob) {
                            ((org.bukkit.entity.Mob) boss).setPersistent(true);
                        }
                    }
                } catch (Exception ignored) {
                    boss = null;
                }
            }
        }

        if (boss == null) {
            EntityType type;
            try {
                type = EntityType.valueOf((typeName == null ? "zombie" : typeName).toUpperCase());
            } catch (IllegalArgumentException e) {
                type = EntityType.ZOMBIE;
            }
            try {
                boss = (LivingEntity) world.spawnEntity(spawnLoc, type);
            } catch (Exception e) {
                return;
            }
            if (boss == null) return;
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
            if (boss instanceof org.bukkit.entity.Mob) {
                ((org.bukkit.entity.Mob) boss).setPersistent(true);
            }
        }

        if (inst.hookContext != null) {
            com.him.dungeons.api.hook.BossHookContext bhc =
                    new com.him.dungeons.api.hook.BossHookContext(
                            inst.hookContext, room, spawnLoc, boss);
            plugin.getHookRegistry().fireBossSpawn(bhc);
            if (bhc.boss == null) {
                if (boss.isValid()) boss.remove();
                return;
            }
            boss = bhc.boss;
        }

        HimDungeons.BossData data = new HimDungeons.BossData(
                boss, applier, inst.dungeonName, inst.worldName, spawnLoc, room, index);
        plugin.registerBoss(inst.worldName, data);
        if (plugin.getBossBarManager() != null) {
            plugin.getBossBarManager().create(inst.worldName);
            plugin.getBossBarManager().setBossName(inst.worldName,
                    typeName == null || typeName.isEmpty() ? "Boss" : typeName);
        }
        if (plugin.getBossPhaseManager() != null) {
            plugin.getBossPhaseManager().initBoss(boss);
        }
        while (inst.objectiveTargets.size() <= index) inst.objectiveTargets.add(new ArrayList<>());
        List<Location> tl = inst.objectiveTargets.get(index);
        tl.clear();
        tl.add(spawnLoc.clone());
    }

    private static RoomInstance findBossRoom(HimDungeons.DungeonInstance inst) {
        if (inst == null || inst.placedRooms == null) return null;
        for (RoomInstance r : inst.placedRooms) {
            if (r != null && "boss".equalsIgnoreCase(r.roomType)) return r;
        }
        for (RoomInstance r : inst.placedRooms) {
            if (r != null && r.baseName != null
                    && r.baseName.toLowerCase().startsWith("boss")) return r;
        }
        return null;
    }

    public void reset(String worldName) {
        progress.remove(worldName);
        required.remove(worldName);
        cursor.remove(worldName);
        removeBar(worldName);
        pendingRoom.remove(worldName);
        started.remove(worldName);
        String prefix = worldName + ":";
        watched.keySet().removeIf(k -> k.startsWith(prefix));
        lastState.keySet().removeIf(k -> k.startsWith(prefix));
        targetMats.remove(worldName);
    }

    public void clearAll() {
        progress.clear();
        required.clear();
        cursor.clear();
        pendingRoom.clear();
        started.clear();
        for (String w : new java.util.ArrayList<>(bars.keySet())) removeBar(w);
    }

    // ==================== 条件触发 ====================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        handle(p, world, ObjectiveConfig.Type.BREAK, e.getBlock().getType(), null, null, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        handle(p, world, ObjectiveConfig.Type.PLACE, e.getBlockPlaced().getType(), null, null, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        ItemStack hand = e.getItem();
        if (hand == null) return;
        handle(p, world, ObjectiveConfig.Type.INTERACT, hand.getType(), hand.serialize(), null, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        String type = e.getRightClicked().getType().name();
        handle(p, world, ObjectiveConfig.Type.ENTITY, null, null, type, e.getRightClicked().getCustomName(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(PlayerPickupItemEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        ItemStack it = e.getItem().getItemStack();
        handle(p, world, ObjectiveConfig.Type.INVENTORY, it.getType(), it.serialize(), null, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFromTo(BlockFromToEvent e) {
        notifyBlockStateInWorld(e.getBlock().getWorld().getName(),
                e.getBlock().getBlockData().getAsString(),
                e.getToBlock().getBlockData().getAsString());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        notifyBlockStateInWorld(e.getBlock().getWorld().getName(),
                e.getBlock().getBlockData().getAsString(),
                e.getNewState().getBlockData().getAsString());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        notifyBlockStateInWorld(e.getBlock().getWorld().getName(),
                e.getBlock().getBlockData().getAsString(),
                e.getNewState().getBlockData().getAsString());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        String world = p.getWorld().getName();
        if (!plugin.dungeonInstances.containsKey(world)) return;
        boolean pending = pendingRoom.contains(world);
        if (!pending && !hasType(p, world, ObjectiveConfig.Type.RETURN_SPAWN)) return;
        if (pending && roomAllowed(p, world)) {
            pendingRoom.remove(world);
            complete(p, world);
            return;
        }
        checkReturnSpawn(p, world);
    }

    /** 玩家进入房间时按配置刷怪（spawnOnEnter） */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegionEnter(com.him.dungeons.api.event.DungeonRegionEnterEvent e) {
        com.him.dungeons.generator.DungeonGenerator.spawnMythicForRoom(plugin, e.getPlayer());
    }

    /** 允许/禁止地牢世界内的命令方块执行 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onServerCommand(ServerCommandEvent e) {
        if (!(e.getSender() instanceof org.bukkit.command.BlockCommandSender)) return;
        org.bukkit.block.Block b = ((org.bukkit.command.BlockCommandSender) e.getSender()).getBlock();
        if (b == null) return;
        String world = b.getWorld().getName();
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        boolean allow = cfg == null || cfg.getBoolean("dungeonInstance.allowCommandBlock", true);
        if (!allow) e.setCancelled(true);
    }

    // ==================== 判定核心 ====================

    /** 外部/内部统一入口：每次只推进一条 */
    public void handle(Player p, String world, ObjectiveConfig.Type type, Material mat,
                       Map<String, Object> item, String entityType, String entityName,
                       Material toMat) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        // 目标系统不影响通关时（必须打 Boss 且 Boss 后不再要求目标）不推进、不提示
        if (!ObjectiveConfig.isEffective(cfg)) return;
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty()) return;

        int matched = -1;
        ObjectiveConfig.Order order = ObjectiveConfig.order(cfg);
        int expect = cursor.getOrDefault(world, 0);
        for (int i = 0; i < conditions.size(); i++) {
            if (order == ObjectiveConfig.Order.SEQUENTIAL && i != expect) continue;
            ObjectiveConfig.Condition c = conditions.get(i);
            if (c.type != type) continue;
            if (matches(c, mat, item, entityType, entityName, toMat)) { matched = i; break; }
        }
        if (matched < 0) return;
        advance(p, world, inst, cfg, conditions, matched, type.name());
    }

    /** 方块状态变化：用完整 BlockData 字符串匹配（能区分红石灯亮灭等 NBT 状态） */
    public void handleBlockState(Player p, String world, String from, String to) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) return;
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty()) return;

        int matched = -1;
        ObjectiveConfig.Order order = ObjectiveConfig.order(cfg);
        int expect = cursor.getOrDefault(world, 0);
        for (int i = 0; i < conditions.size(); i++) {
            if (order == ObjectiveConfig.Order.SEQUENTIAL && i != expect) continue;
            ObjectiveConfig.Condition c = conditions.get(i);
            if (c.type != ObjectiveConfig.Type.BLOCK_STATE) continue;
            if (c.fromState == null || c.toState == null) continue;
            if (c.fromState.equals(from) && c.toState.equals(to)) { matched = i; break; }
        }
        if (matched < 0) return;
        advance(p, world, inst, cfg, conditions, matched, "BLOCK_STATE");
    }

    /** 推进一条条件并判定是否结算 */
    private void advance(Player p, String world, HimDungeons.DungeonInstance inst,
                         FileConfiguration cfg, List<ObjectiveConfig.Condition> conditions,
                         int matched, String typeName) {
        Map<Integer, Integer> d = progress.computeIfAbsent(world, k -> new ConcurrentHashMap<>());
        Map<Integer, Integer> need = required.computeIfAbsent(world, k -> new ConcurrentHashMap<>());
        int want = need.computeIfAbsent(matched, k -> conditions.get(matched).rollCount());

        int cur = d.getOrDefault(matched, 0) + 1;
        d.put(matched, cur);
        if (cur < want) {
            if (p != null) MessageUtil.sendMessage(p, "objective.count-progress",
                    "index", matched + 1, "done", cur, "need", want);
            updateBar(world);
            spawnActiveBosses(inst);
            return;
        }
        if (ObjectiveConfig.order(cfg) == ObjectiveConfig.Order.SEQUENTIAL) {
            cursor.put(world, matched + 1);
        }

        if (p != null) MessageUtil.sendMessage(p, "objective.condition-done",
                "index", matched + 1, "total", conditions.size());
        Bukkit.getPluginManager().callEvent(new DungeonObjectiveConditionEvent(
                inst.hookContext, p, matched, typeName));
        updateBar(world);

        boolean all = ObjectiveConfig.logic(cfg) == ObjectiveConfig.Logic.AND;
        int doneNow = countDone(world, d, conditions);
        boolean satisfied = all ? doneNow >= conditions.size() : doneNow > 0;
        if (!satisfied) {
            if (p != null) MessageUtil.sendMessage(p, "objective.progress",
                    "done", doneNow, "total", conditions.size());
            spawnActiveBosses(inst);
            return;
        }
        if (p != null && !roomAllowed(p, world)) {
            pendingRoom.add(world);
            MessageUtil.sendMessage(p, "objective.wait-room");
            return;
        }
        pendingRoom.remove(world);
        complete(p, world);
    }

    /** 已完成（次数达标）的条件数；优先用运行期随机出的 need */
    private int countDone(String world, Map<Integer, Integer> d, List<ObjectiveConfig.Condition> conditions) {
        Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
        int n = 0;
        for (int i = 0; i < conditions.size(); i++) {
            int req = need.getOrDefault(i, conditions.get(i).count);
            if (d.getOrDefault(i, 0) >= req) n++;
        }
        return n;
    }

    private boolean hasType(Player p, String world, ObjectiveConfig.Type type) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return false;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg)) return false;
        for (ObjectiveConfig.Condition c : ObjectiveConfig.conditions(cfg)) {
            if (c.type == type) return true;
        }
        return false;
    }

    private void checkReturnSpawn(Player p, String world) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null || inst.spawnLocation == null) return;
        Location s = inst.spawnLocation;
        Location l = p.getLocation();
        if (Math.abs(l.getX() - s.getX()) <= 1
                && Math.abs(l.getY() - s.getY()) <= 1
                && Math.abs(l.getZ() - s.getZ()) <= 1) {
            handle(p, world, ObjectiveConfig.Type.RETURN_SPAWN, null, null, null, null, null);
        }
    }

    private boolean matches(ObjectiveConfig.Condition c, Material mat, Map<String, Object> item,
                            String entityType, String entityName, Material toMat) {
        switch (c.type) {
            case BREAK:
            case PLACE:
                return c.material != null && c.material == mat;
            case INTERACT:
                ItemStack want = ObjectiveConfig.itemOf(c);
                if (want == null) return false;
                ItemStack got = item == null ? null : ItemStack.deserialize(item);
                return got != null && want.isSimilar(got);
            case INVENTORY:
                return c.material != null && c.material == mat;
            case ENTITY:
                if (c.entityType == null || !c.entityType.equalsIgnoreCase(entityType)) return false;
                if (c.entityName == null || c.entityName.isEmpty()) return true;
                return c.entityName.equals(entityName);
            case BLOCK_STATE:
                return c.material != null && c.toMaterial != null
                        && c.material == mat && c.toMaterial == toMat;
            case RETURN_SPAWN:
                return true;
            default:
                return false;
        }
    }

    private boolean roomAllowed(Player p, String world) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return false;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        RoomInstance room = DungeonAPI.currentRoom(p);
        if (room == null) return false;

        if (ObjectiveConfig.isRequireRoom(cfg)) {
            List<String> rooms = ObjectiveConfig.rooms(cfg);
            if (rooms.isEmpty()) return false;
            boolean hit = false;
            for (String r : rooms) {
                if (r == null) continue;
                if (r.equals(room.baseName) || r.equals(room.type)) { hit = true; break; }
                if (room.baseName != null && room.baseName.endsWith("/" + r)) { hit = true; break; }
                if (r.endsWith("/" + room.baseName)) { hit = true; break; }
            }
            if (!hit) return false;
        }

        if (ObjectiveConfig.isRequireRoomType(cfg)) {
            List<String> types = ObjectiveConfig.roomTypes(cfg);
            if (types.isEmpty()) return false;
            String actual = room.roomType == null ? "" : room.roomType.toLowerCase();
            boolean hit = false;
            for (String t : types) {
                if (t == null) continue;
                String want = t.toLowerCase();
                if (want.equals(actual)) { hit = true; break; }
                if ((want.equals("mainpath") || want.equals("branch")) && actual.equals("normal")) { hit = true; break; }
            }
            if (!hit) return false;
        }
        return true;
    }

    private void complete(Player p, String world) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return;
        if (p != null) MessageUtil.sendMessage(p, "objective.complete");
        removeBar(world);
        ConfigApplier applier = plugin.configAppliers.get(world);
        plugin.getBossListener().finishDungeon(inst, applier);
    }

    // ==================== 目标 BossBar ====================

    /** 玩家进入地牢时立即创建/刷新目标 BossBar，无需先完成一个条件 */
    public void onEnter(Player p, String world) {
        if (p == null || world == null) return;
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) return;
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg) || !ObjectiveConfig.isShowNext(cfg)) return;
        if (ObjectiveConfig.conditions(cfg).isEmpty()) return;
        BossBar bar = bars.computeIfAbsent(world,
                w -> Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID));
        bar.addPlayer(p);
        updateBar(world);
    }

    /** 玩家离开地牢时从目标 BossBar 移除 */
    public void onLeave(Player p) {
        if (p == null) return;
        for (BossBar bar : bars.values()) bar.removePlayer(p);
    }

    private void updateBar(String world) {
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(world);
        if (inst == null) { removeBar(world); return; }
        FileConfiguration cfg = com.him.dungeons.util.ConfigUtil.getDungeonConfig(inst.dungeonName);
        if (!ObjectiveConfig.isEffective(cfg) || !ObjectiveConfig.isShowNext(cfg)) {
            removeBar(world);
            return;
        }
        List<ObjectiveConfig.Condition> conditions = ObjectiveConfig.conditions(cfg);
        if (conditions.isEmpty()) { removeBar(world); return; }

        BossBar bar = bars.computeIfAbsent(world,
                w -> Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID));
        Map<Integer, Integer> d = progress.getOrDefault(world, Map.of());
        int total = conditions.size();
        int done = countDone(world, d, conditions);
        int idx = currentIndex(world, cfg, d, conditions);

        String title;
        if (idx < 0 || done >= total) {
            title = LanguageManager.get("objective.all-done");
        } else {
            ObjectiveConfig.Condition c = conditions.get(idx);
            Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
            int req = Math.max(1, need.getOrDefault(idx, c.count));
            int curN = Math.min(d.getOrDefault(idx, 0), req);
            String detail = describe(c) + (req > 1 ? " (" + curN + "/" + req + ")" : "");
            title = LanguageManager.get("objective.bar",
                    "index", idx + 1, "total", total, "detail", detail);
        }
        bar.setTitle(title);
        bar.setProgress(overallProgress(world, d, conditions));
        for (UUID id : inst.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) bar.addPlayer(p);
        }
    }

    /** 当前应展示的条件下标；-1 表示全部完成 */
    private int currentIndex(String world, FileConfiguration cfg, Map<Integer, Integer> d,
                             List<ObjectiveConfig.Condition> conditions) {
        int total = conditions.size();
        if (ObjectiveConfig.order(cfg) == ObjectiveConfig.Order.SEQUENTIAL) {
            int idx = cursor.getOrDefault(world, 0);
            return idx >= total ? -1 : idx;
        }
        Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
        for (int i = 0; i < total; i++) {
            int req = Math.max(1, need.getOrDefault(i, conditions.get(i).count));
            if (d.getOrDefault(i, 0) < req) return i;
        }
        return -1;
    }

    /** BossBar 总进度（含单个条件的部分进度） */
    private float overallProgress(String world, Map<Integer, Integer> d,
                                  List<ObjectiveConfig.Condition> conditions) {
        if (conditions.isEmpty()) return 0f;
        Map<Integer, Integer> need = required.getOrDefault(world, Map.of());
        double sum = 0;
        for (int i = 0; i < conditions.size(); i++) {
            int req = Math.max(1, need.getOrDefault(i, conditions.get(i).count));
            sum += Math.min(d.getOrDefault(i, 0), req) / (double) req;
        }
        return (float) Math.max(0, Math.min(1, sum / conditions.size()));
    }

    /** 把条件转成玩家看得懂的说明 */
    private String describe(ObjectiveConfig.Condition c) {
        switch (c.type) {
            case BREAK:
                return LanguageManager.get("objective.desc-break", "target", matName(c.material));
            case PLACE:
                return LanguageManager.get("objective.desc-place", "target", matName(c.material));
            case INTERACT: {
                ItemStack it = ObjectiveConfig.itemOf(c);
                return LanguageManager.get("objective.desc-interact",
                        "target", it == null ? "" : it.getType().name().toLowerCase());
            }
            case INVENTORY:
                return LanguageManager.get("objective.desc-inventory", "target", matName(c.material));
            case ENTITY:
                return LanguageManager.get("objective.desc-entity", "target", entityLabel(c));
            case BLOCK_STATE:
                return LanguageManager.get("objective.desc-block-state",
                        "from", stateLabel(c.fromState, c.material),
                        "to", stateLabel(c.toState, c.toMaterial));
            case RETURN_SPAWN:
                return LanguageManager.get("objective.desc-return-spawn");
            case BOSS:
                return LanguageManager.get("player".equalsIgnoreCase(c.spawnRoom)
                        ? "objective.desc-boss-player" : "objective.desc-boss-bossroom");
            default:
                return "";
        }
    }

    private static String matName(Material m) {
        return m == null ? "" : m.name().toLowerCase();
    }

    private static String entityLabel(ObjectiveConfig.Condition c) {
        if (c.entityType == null) return "";
        return (c.entityName == null || c.entityName.isEmpty())
                ? c.entityType : c.entityType + "(" + c.entityName + ")";
    }

    private static String stateLabel(String state, Material fallback) {
        if (state != null && !state.isEmpty()) return state.replace("minecraft:", "");
        return matName(fallback);
    }

    private void removeBar(String world) {
        BossBar bar = bars.remove(world);
        if (bar != null) bar.removeAll();
    }

    // ==================== 外部接口 ====================

    /** 外部通知：背包出现某物品 */
    public void notifyInventory(Player p, ItemStack item) {
        if (p == null || item == null) return;
        handle(p, p.getWorld().getName(), ObjectiveConfig.Type.INVENTORY,
                item.getType(), item.serialize(), null, null, null);
    }

    /** 外部通知：世界内某方块状态变化 */
    public void notifyBlockState(String world, String from, String to) {
        notifyBlockStateInWorld(world, from, to);
    }

    private void notifyBlockStateInWorld(String world, String from, String to) {
        HimDungeons.DungeonInstance inst = plugin.dungeonInstances.get(world);
        if (inst == null) return;
        for (UUID id : inst.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) handleBlockState(p, world, from, to);
        }
    }
}