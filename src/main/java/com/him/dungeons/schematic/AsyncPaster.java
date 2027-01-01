package com.him.dungeons.schematic;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.util.BlockDataRotator;
import com.him.dungeons.util.RoomInstance;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import net.querz.nbt.io.NBTOutputStream;
import net.querz.nbt.io.NamedTag;
import java.io.ByteArrayOutputStream;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 异步原理图粘贴器。
 * 替代 WorldEdit 的 Operations.completeLegacy()。
 *
 * <p>流程：
 * <ol>
 *   <li>异步读取并解析原理图文件</li>
 *   <li>异步预计算所有方块位置和旋转后的 BlockData</li>
 *   <li>主线程分刻批量提交 setBlockData</li>
 * </ol>
 */
public final class AsyncPaster {

    private AsyncPaster() {}

    /** 每 tick 提交的方块数量（可根据服务器性能调整） */
    private static int getBlocksPerTick() { return com.him.dungeons.util.ConfigUtil.getPasteSpeed(); }

    /**
     * 异步粘贴原理图。
     *
     * @param world        目标世界
     * @param anchor       锚点位置
     * @param schematicFile 原理图文件
     * @param rotationTimes 顺时针旋转次数（0-3）
     * @param formatVersion 格式版本（2 或 3），传 0 自动检测
     * @param callback     完成回调
     */
    public static void pasteAsync(World world, Location anchor, File schematicFile,
                                  int rotationTimes, int formatVersion,
                                  Consumer<Boolean> callback) {
        Bukkit.getScheduler().runTaskAsynchronously(HimDungeons.getInstance(), () -> {
            NbtSchematic schem = SpongeSchematicReader.read(schematicFile, formatVersion);
            if (schem == null) {
                Bukkit.getScheduler().runTask(HimDungeons.getInstance(),
                        () -> callback.accept(false));
                return;
            }

            List<BlockPlacement> placements = new ArrayList<>(schem.width * schem.height * schem.length);
            for (int y = 0; y < schem.height; y++) {
                for (int z = 0; z < schem.length; z++) {
                    for (int x = 0; x < schem.width; x++) {
                        BlockData data = schem.getBlockData(x, y, z);
                        if (data == null || data.getMaterial().isAir()) continue;
                        BlockData rotatedData = BlockDataRotator.rotate(data, rotationTimes);
                        int[] pos = rotate90Y(x, y, z, rotationTimes);
                        placements.add(new BlockPlacement(
                                anchor.getBlockX() + pos[0],
                                anchor.getBlockY() + pos[1],
                                anchor.getBlockZ() + pos[2],
                                rotatedData
                        ));
                    }
                }
            }

            // 收集方块实体
            List<BlockEntityPlacement> blockEntities = new ArrayList<>();
            if (schem.blockEntities != null) {
                for (NbtSchematic.BlockEntityData be : schem.blockEntities) {
                    int[] pos = rotate90Y(be.x, be.y, be.z, rotationTimes);
                    blockEntities.add(new BlockEntityPlacement(
                            anchor.getBlockX() + pos[0],
                            anchor.getBlockY() + pos[1],
                            anchor.getBlockZ() + pos[2],
                            be.id, be.nbtData));
                }
            }
        });
    }

    /** 分刻批量提交方块 */
    private static void submitInBatches(World world, List<BlockPlacement> placements,
                                         int startIndex, Consumer<Boolean> callback) {
        int end = Math.min(startIndex + getBlocksPerTick(), placements.size());
        for (int i = startIndex; i < end; i++) {
            BlockPlacement bp = placements.get(i);
            Block block = world.getBlockAt(bp.x, bp.y, bp.z);
            block.setBlockData(bp.data, false);
        }

        if (end < placements.size()) {
            Bukkit.getScheduler().runTaskLater(HimDungeons.getInstance(),
                    () -> submitInBatches(world, placements, end, callback), 1L);
        } else {
            callback.accept(true);
        }
    }

    /**
     * 90°整数倍坐标旋转，纯整数运算。
     * (x, y, z) → 顺时针旋转 times 次后的坐标
     */
    public static int[] rotate90Y(int x, int y, int z, int times) {
        times = ((times % 4) + 4) % 4;
        return switch (times) {
            case 1 -> new int[]{-z, y, x};
            case 2 -> new int[]{-x, y, -z};
            case 3 -> new int[]{z, y, -x};
            default -> new int[]{x, y, z};
        };
    }

    /** 方块放置数据 */
    private static class BlockPlacement {
        final int x, y, z;
        final BlockData data;

        BlockPlacement(int x, int y, int z, BlockData data) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.data = data;
        }
    }
    // ==================== 批量粘贴（多房间一次性提交） ====================

public static final class BatchRequest {
    public final Location anchor;
    public final File schematicFile;
    public final int rotationTimes;
    public final int formatVersion;
    public final Object tag;
    public final List<RoomInstance.DecorationInstance> decorations;
    public final List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities;
    public final Map<com.him.dungeons.util.Pos3, BlockData> inlineBlocks;

    public BatchRequest(Location anchor, File schematicFile, int rotationTimes, int formatVersion, Object tag,
                        List<RoomInstance.DecorationInstance> decorations,
                        List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities) {
        this(anchor, schematicFile, rotationTimes, formatVersion, tag, decorations, blockEntities, null);
    }

    public BatchRequest(Location anchor, File schematicFile, int rotationTimes, int formatVersion, Object tag,
                        List<RoomInstance.DecorationInstance> decorations,
                        List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities,
                        Map<com.him.dungeons.util.Pos3, BlockData> inlineBlocks) {
        this.anchor = anchor;
        this.schematicFile = schematicFile;
        this.rotationTimes = rotationTimes;
        this.formatVersion = formatVersion;
        this.tag = tag;
        this.decorations = decorations != null ? decorations : java.util.Collections.emptyList();
        this.blockEntities = blockEntities != null ? blockEntities : java.util.Collections.emptyList();
        this.inlineBlocks = inlineBlocks != null ? inlineBlocks : java.util.Collections.emptyMap();
    }
}



    private static final class RoomBoundary {
        final int startIdx, endIdx;
        RoomBoundary(int s, int e) { this.startIdx = s; this.endIdx = e; }
    }

    /**
     * 批量粘贴多个房间：一次性异步读取全部 schem + 一次性在主线程分 tick 提交。
     * 相比串行 pasteAsync，消除了每个房间 3 次线程调度往返（每房约省 100~150ms）。
     *
     * @param requests   房间粘贴请求列表（顺序即回调顺序）
     * @param onRoomDone 每个房间粘贴完成时回调（主线程），参数 (request, schem)，
     *                   schem 可能为 null（该房 schem 读取失败）
     * @param onComplete 全部完成回调（主线程），true = 无 schem 读取失败
     */
    public static void pasteBatchAsync(World world, List<BatchRequest> requests,
                                       BiConsumer<BatchRequest, NbtSchematic> onRoomDone,
                                       Consumer<Boolean> onComplete) {
        if (requests == null || requests.isEmpty()) {
            if (onComplete != null) onComplete.accept(true);
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(HimDungeons.getInstance(), () -> {
            List<PlacedBlockPublic> all = new ArrayList<>();
            List<BlockEntityPlacement> allBlockEntities = new ArrayList<>();
            List<RoomBoundary> bounds = new ArrayList<>();
            List<NbtSchematic> schems = new ArrayList<>();
            java.util.Map<com.him.dungeons.util.Pos3, Boolean> occupiedNonAir = new java.util.HashMap<>();
            boolean anyFail = false;

            for (BatchRequest req : requests) {
                int startIdx = all.size();
                boolean hasInline = !req.inlineBlocks.isEmpty();
                NbtSchematic schem = req.schematicFile == null
                        ? null : SpongeSchematicReader.read(req.schematicFile, req.formatVersion);
                if (schem == null && !hasInline) {
                    anyFail = true;
                    schems.add(null);
                    bounds.add(new RoomBoundary(startIdx, startIdx));
                    continue;
                }
                schems.add(schem);
                java.util.Map<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> roomMap = new java.util.LinkedHashMap<>();
                if (schem != null) {
                    readSchemToMap(roomMap, schem, req.anchor, req.rotationTimes, com.him.dungeons.util.Pos3.at(0,0,0), false);
                }
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> ie : req.inlineBlocks.entrySet()) {
                    if (Boolean.TRUE.equals(occupiedNonAir.get(ie.getKey()))) continue;
                    roomMap.put(ie.getKey(), ie.getValue());
                }
                for (RoomInstance.DecorationInstance deco : req.decorations) {
                    NbtSchematic decoSchem = SpongeSchematicReader.read(deco.file, req.formatVersion);
                    if (decoSchem != null) {
                        // 如果 replace=true，则把装饰的“空气”也放进去，实现挖空覆盖
                        readSchemToMap(roomMap, decoSchem, req.anchor, req.rotationTimes, deco.offset, deco.replace);
                    }
                }
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> entry : roomMap.entrySet()) {
                    occupiedNonAir.put(entry.getKey(), !entry.getValue().getMaterial().isAir());
                }

                // 3. 将合并后的 Map 转换回全局 List
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> entry : roomMap.entrySet()) {
                    com.him.dungeons.util.Pos3 p = entry.getKey();
                    all.add(new PlacedBlockPublic(p.getX(), p.getY(), p.getZ(), entry.getValue()));
                }

                // 4. 收集方块实体（不参与覆盖逻辑，直接追加）
                if (schem != null && schem.blockEntities != null) {
                    for (NbtSchematic.BlockEntityData be : schem.blockEntities) {
                        int[] pos = rotate90Y(be.x, be.y, be.z, req.rotationTimes);
                        allBlockEntities.add(new BlockEntityPlacement(
                                req.anchor.getBlockX() + pos[0],
                                req.anchor.getBlockY() + pos[1],
                                req.anchor.getBlockZ() + pos[2],
                                be.id, be.nbtData
                        ));
                    }
                }
                
                // 追加装饰自带的方块实体（如装饰里有箱子）
                for (RoomInstance.DecorationInstance deco : req.decorations) {
                    NbtSchematic decoSchem = SpongeSchematicReader.read(deco.file, req.formatVersion);
                    if (decoSchem != null && decoSchem.blockEntities != null) {
                        for (NbtSchematic.BlockEntityData be : decoSchem.blockEntities) {
                            int lx = be.x + deco.offset.getX();
                            int ly = be.y + deco.offset.getY();
                            int lz = be.z + deco.offset.getZ();
                            int[] pos = rotate90Y(lx, ly, lz, req.rotationTimes);
                            allBlockEntities.add(new BlockEntityPlacement(
                                    req.anchor.getBlockX() + pos[0],
                                    req.anchor.getBlockY() + pos[1],
                                    req.anchor.getBlockZ() + pos[2],
                                    be.id, be.nbtData
                            ));
                        }
                    }
                }

                bounds.add(new RoomBoundary(startIdx, all.size()));
            }

            final boolean finalAnyFail = anyFail;
// 尝试快速粘贴
boolean fastPasteEnabled = com.him.dungeons.util.ConfigUtil.isFastPasteEnabled();
if (fastPasteEnabled && NmsFastPaster.isAvailable()) {
    try {
        Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () -> {
            try {
                NmsFastPaster.pasteBatch(world, all, ok -> {
                    // ★ 延迟 2 tick 统一应用方块实体
                    Bukkit.getScheduler().runTaskLater(HimDungeons.getInstance(), () -> {
                        applyBlockEntitiesFromYaml(world, requests);
                        for (int i = 0; i < requests.size(); i++) {
                            onRoomDone.accept(requests.get(i), schems.get(i));
                        }
                        onComplete.accept(ok && !finalAnyFail);
                    }, 2L);
                });
            } catch (NmsFastPaster.FastPasteUnavailableException e) {
                HimDungeons.getInstance().getLogger().warning("[快速粘贴] 执行失败，回退普通粘贴: " + e.getMessage());
                // 回退普通粘贴
                Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () ->
                        submitBatch(world, all, bounds, requests, schems, 0, 0, onRoomDone,
                                ok -> {
                                    if (ok) {
                                        Bukkit.getScheduler().runTaskLater(HimDungeons.getInstance(), () -> {
                                            applyBlockEntitiesFromYaml(world, requests);
                                            onComplete.accept(!finalAnyFail);
                                        }, 2L);
                                    } else {
                                        onComplete.accept(false);
                                    }
                                }));
            }
        });
        return;
    } catch (Exception e) {
        HimDungeons.getInstance().getLogger().warning("[快速粘贴] 调度失败，回退普通粘贴: " + e.getMessage());
    }
}

// 普通粘贴
Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () ->
        submitBatch(world, all, bounds, requests, schems, 0, 0, onRoomDone,
                ok -> {
                    if (ok) {
                        Bukkit.getScheduler().runTaskLater(HimDungeons.getInstance(), () -> {
                            applyBlockEntitiesFromYaml(world, requests);
                            onComplete.accept(!finalAnyFail);
                        }, 2L);
                    } else {
                        onComplete.accept(false);
                    }
                }));
        });
    }
/** 统一处理所有 BatchRequest 中的 BlockEntity / 插件方块数据 */
private static void applyBlockEntitiesFromYaml(World world, List<BatchRequest> requests) {
    for (BatchRequest req : requests) {
        if (req.blockEntities.isEmpty()) continue;
        
        for (com.him.dungeons.generator.RoomConfig.BlockEntityPlacement be : req.blockEntities) {
            // 计算世界坐标（含旋转）
            com.him.dungeons.util.Pos3 rel = com.him.dungeons.util.Pos3.at(be.x, be.y, be.z);
            com.him.dungeons.util.Pos3 rotated = com.him.dungeons.util.TransformUtil.rotatePos(rel, req.rotationTimes);
            int wx = req.anchor.getBlockX() + rotated.getX();
            int wy = req.anchor.getBlockY() + rotated.getY();
            int wz = req.anchor.getBlockZ() + rotated.getZ();

            byte[] raw;
            try {
                raw = java.util.Base64.getDecoder().decode(be.data);
            } catch (Exception e) {
                continue;
            }
            // 插件方块数据是 Base64(JSON)，以 '{' 开头；原版方块实体是二进制 NBT（首字节 0x0A）
            String asText = new String(raw, java.nio.charset.StandardCharsets.UTF_8).trim();
            if (asText.startsWith("{")) {
                // 插件物品（Slimefun 等）：交给 Provider 恢复。方块已由原理图/原版 NBT 就位
                com.him.dungeons.provider.ProviderRegistry.placeFromData(
                        world.getBlockAt(wx, wy, wz), asText);
                continue;
            }

            org.bukkit.block.BlockState state = world.getBlockAt(wx, wy, wz).getState();
            try {
                com.him.dungeons.util.BlockEntityNbtHelper.deserialize(state, raw);
            } catch (Exception e) {
                HimDungeons.getInstance().getLogger().warning("[BlockEntity] YAML 解析失败: " + e.getMessage());
            }
        }
    }
}
    private static void submitBatch(World world, List<PlacedBlockPublic> all,
                                    List<RoomBoundary> bounds,
                                    List<BatchRequest> requests, List<NbtSchematic> schems,
                                    int startIdx, int roomIdx,
                                    BiConsumer<BatchRequest, NbtSchematic> onRoomDone,
                                    Consumer<Boolean> onComplete) {
        int perTick = getBlocksPerTick();
        int end = Math.min(startIdx + perTick, all.size());
        for (int i = startIdx; i < end; i++) {
            PlacedBlockPublic bp = all.get(i);
            world.getBlockAt(bp.x, bp.y, bp.z).setBlockData(bp.data, false);
        }

        int ri = roomIdx;
        while (ri < bounds.size() && bounds.get(ri).endIdx <= end) {
            if (onRoomDone != null) onRoomDone.accept(requests.get(ri), schems.get(ri));
            ri++;
        }

        if (end < all.size()) {
            final int s = end, r = ri;
            Bukkit.getScheduler().runTaskLater(HimDungeons.getInstance(),
                    () -> submitBatch(world, all, bounds, requests, schems, s, r, onRoomDone, onComplete), 1L);
        } else {
            if (onComplete != null) onComplete.accept(true);
        }
    }
    // ==================== 方块实体（BlockEntities）支持 ====================

    /** 方块实体放置数据（世界坐标 + 原始 NBT 数据） */
    public static final class BlockEntityPlacement {
        public final int x, y, z;
        /** 形如 "minecraft:chest" / "minecraft:sign" / "minecraft:mob_spawner" */
        public final String id;
        /** 原始 NBT 数据；value 为 net.querz.nbt.tag.Tag 或基础类型 */
        public final java.util.Map<String, Object> nbtData;

        public BlockEntityPlacement(int x, int y, int z, String id,
                                    java.util.Map<String, Object> nbtData) {
            this.x = x; this.y = y; this.z = z;
            this.id = id;
            this.nbtData = nbtData;
        }
    }




    private static boolean trySetSpawnerType(org.bukkit.block.CreatureSpawner spawner, String raw) {
        try {
            String name = raw.replace("minecraft:", "");
            org.bukkit.entity.EntityType type = org.bukkit.entity.EntityType.fromName(name);
            if (type != null) { spawner.setSpawnedType(type); return true; }
        } catch (Exception ignored) {}
        return false;
    }

    /** 世界坐标 + 旋转后的 BlockData，供快速粘贴模块读取 */
    public static final class PlacedBlockPublic {
        public final int x, y, z;
        public final BlockData data;

        public PlacedBlockPublic(int x, int y, int z, BlockData data) {
            this.x = x; this.y = y; this.z = z; this.data = data;
        }
    }
    /**
     * 只计算不粘贴：读取 schem + 旋转 → 返回 PlacedBlockPublic 列表。
     * 用于池子预计算。
     */
    public static void computeBatchAsync(List<BatchRequest> requests,
                                         BiConsumer<BatchRequest, NbtSchematic> onRoomComputed,
                                         Consumer<List<PlacedBlockPublic>> onComplete) {
        Bukkit.getScheduler().runTaskAsynchronously(HimDungeons.getInstance(), () -> {
            List<PlacedBlockPublic> all = new ArrayList<>();
            List<NbtSchematic> schems = new ArrayList<>();
            java.util.Map<com.him.dungeons.util.Pos3, Boolean> occupiedNonAir = new java.util.HashMap<>();
            
            for (BatchRequest req : requests) {
                boolean hasInline = !req.inlineBlocks.isEmpty();
                NbtSchematic schem = req.schematicFile == null
                        ? null : SpongeSchematicReader.read(req.schematicFile, req.formatVersion);
                schems.add(schem);
                if (schem == null && !hasInline) continue;

                // ★ 核心：使用 Map 合并基础方块和装饰
                java.util.Map<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> roomMap = new java.util.LinkedHashMap<>();
                
                // 1. 基础
                if (schem != null) {
                    readSchemToMap(roomMap, schem, req.anchor, req.rotationTimes, com.him.dungeons.util.Pos3.at(0, 0, 0), false);
                }
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> ie : req.inlineBlocks.entrySet()) {
                    if (Boolean.TRUE.equals(occupiedNonAir.get(ie.getKey()))) continue;
                    roomMap.put(ie.getKey(), ie.getValue());
                }
                
                // 2. 装饰
                for (RoomInstance.DecorationInstance deco : req.decorations) {
                    NbtSchematic decoSchem = SpongeSchematicReader.read(deco.file, req.formatVersion);
                    if (decoSchem != null) {
                        readSchemToMap(roomMap, decoSchem, req.anchor, req.rotationTimes, deco.offset, deco.replace);
                    }
                }
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> entry : roomMap.entrySet()) {
                    occupiedNonAir.put(entry.getKey(), !entry.getValue().getMaterial().isAir());
                }

                // 3. 写入全局列表
                for (java.util.Map.Entry<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> entry : roomMap.entrySet()) {
                    com.him.dungeons.util.Pos3 p = entry.getKey();
                    all.add(new PlacedBlockPublic(p.getX(), p.getY(), p.getZ(), entry.getValue()));
                }
            }
            
            final List<PlacedBlockPublic> finalAll = all;
            final List<NbtSchematic> finalSchems = schems;
            
            Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () -> {
                if (onRoomComputed != null) {
                    for (int i = 0; i < requests.size(); i++) {
                        onRoomComputed.accept(requests.get(i), finalSchems.get(i));
                    }
                }
                onComplete.accept(finalAll);
            });
        });
    }
    /**
     * 将原理图的数据读取到 Map 中。
     * 利用 Map 的 put 覆盖特性，实现装饰对基础方块的替换。
     */
    private static void readSchemToMap(java.util.Map<com.him.dungeons.util.Pos3, org.bukkit.block.data.BlockData> map,
                                       NbtSchematic schem, Location anchor, int rotation,
                                       com.him.dungeons.util.Pos3 offset, boolean includeAir) {
        if (schem == null) return;
        for (int y = 0; y < schem.height; y++) {
            for (int z = 0; z < schem.length; z++) {
                for (int x = 0; x < schem.width; x++) {
                    org.bukkit.block.data.BlockData data = schem.getBlockData(x, y, z);
                    if (data == null) continue;
                    // 如果不是替换模式，跳过空气方块
                    if (data.getMaterial().isAir() && !includeAir) continue;

                    // 应用装饰偏移量
                    int lx = x + offset.getX();
                    int ly = y + offset.getY();
                    int lz = z + offset.getZ();

                    // 旋转局部坐标
                    int[] pos = rotate90Y(lx, ly, lz, rotation);
                    
                    // 计算世界坐标
                    int wx = anchor.getBlockX() + pos[0];
                    int wy = anchor.getBlockY() + pos[1];
                    int wz = anchor.getBlockZ() + pos[2];

                    // 旋转 BlockData 状态
                    org.bukkit.block.data.BlockData rotatedData = BlockDataRotator.rotate(data, rotation);
                    
                    map.put(com.him.dungeons.util.Pos3.at(wx, wy, wz), rotatedData);
                }
            }
        }
    }
}