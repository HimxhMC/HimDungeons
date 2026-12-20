package com.him.dungeons.generator;

import com.him.dungeons.schematic.AsyncPaster.BlockEntityPlacement;
import com.him.dungeons.util.Pos3;
import com.him.dungeons.util.RoomUse;
import com.him.dungeons.util.YamlDoorUtil;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;

/**
 * 单个房间的合并配置（从单文件 &lt;baseName&gt;.yml 或旧 _*.yml 读取）。
 *
 * <p>字段语义见 {@code docs/room-format.md}（如有）。</p>
 */
public final class RoomConfig {

    public final String baseName;
    /** 房间类型（自由文本）；缺失时回退为 baseName 前缀 */
    public final String type;
    /** 用途集合；缺失时全部 true */
    public final RoomUse use;

    public final List<YamlDoorUtil.DoorAnchor> doors;
    public final List<Map<String, Object>> chests;
    public final Vector spawn;
    public final Vector checkpoint;
    public final List<DecorationConfig> decorations;
    public final List<BlockEntityPlacement> blockEntities;
    /** 该房间最少生成次数（null = 不限制） */
    public final Integer minCount;
    /** 该房间最多生成次数（null = 不限制） */
    public final Integer maxCount;
    /** Slimefun 方块（按坐标存 BlockInfo JSON，不走原版方块实体） */
    public final List<SlimefunPlacement> slimefun;
    /** 其他插件物品：配置键 → 条目列表（由 ItemProvider.configKey 决定） */
    public final Map<String, List<Map<String, Object>>> pluginItems;

    public RoomConfig(String baseName, String type, RoomUse use,
                      List<YamlDoorUtil.DoorAnchor> doors,
                      List<Map<String, Object>> chests,
                      Vector spawn, Vector checkpoint,
                      List<DecorationConfig> decorations,
                      List<BlockEntityPlacement> blockEntities) {
        this(baseName, type, use, doors, chests, spawn, checkpoint,
                decorations, blockEntities, null, null, null);
    }

    public RoomConfig(String baseName, String type, RoomUse use,
                      List<YamlDoorUtil.DoorAnchor> doors,
                      List<Map<String, Object>> chests,
                      Vector spawn, Vector checkpoint,
                      List<DecorationConfig> decorations,
                      List<BlockEntityPlacement> blockEntities,
                      Integer minCount, Integer maxCount) {
        this(baseName, type, use, doors, chests, spawn, checkpoint,
                decorations, blockEntities, minCount, maxCount, null);
    }

    public RoomConfig(String baseName, String type, RoomUse use,
                      List<YamlDoorUtil.DoorAnchor> doors,
                      List<Map<String, Object>> chests,
                      Vector spawn, Vector checkpoint,
                      List<DecorationConfig> decorations,
                      List<BlockEntityPlacement> blockEntities,
                      Integer minCount, Integer maxCount,
                      List<SlimefunPlacement> slimefun) {
        this(baseName, type, use, doors, chests, spawn, checkpoint,
                decorations, blockEntities, minCount, maxCount, slimefun, null);
    }

    public RoomConfig(String baseName, String type, RoomUse use,
                      List<YamlDoorUtil.DoorAnchor> doors,
                      List<Map<String, Object>> chests,
                      Vector spawn, Vector checkpoint,
                      List<DecorationConfig> decorations,
                      List<BlockEntityPlacement> blockEntities,
                      Integer minCount, Integer maxCount,
                      List<SlimefunPlacement> slimefun,
                      Map<String, List<Map<String, Object>>> pluginItems) {
        this.baseName = baseName;
        this.type = type;
        this.use = use != null ? use : RoomUse.ALL;
        this.doors = doors != null ? doors : List.of();
        this.chests = chests != null ? chests : List.of();
        this.spawn = spawn;
        this.checkpoint = checkpoint;
        this.decorations = decorations != null ? decorations : List.of();
        this.blockEntities = blockEntities != null ? blockEntities : List.of();
        this.minCount = minCount;
        this.maxCount = maxCount;
        this.slimefun = slimefun != null ? slimefun : List.of();
        this.pluginItems = pluginItems != null ? pluginItems : Map.of();
    }

    /** Slimefun 方块放置记录 */
    public static class SlimefunPlacement {
        public final int x, y, z;
        public final String json;
        public SlimefunPlacement(int x, int y, int z, String json) {
            this.x = x; this.y = y; this.z = z; this.json = json;
        }
    }
public static class DecorationConfig {
    public final String id;
    public final String structure;
    public final double probability;
    public final List<Pos3> positions;
    public final boolean replace;
    public final List<String> conflicts;
    public final List<String> requires;
    /** 该装饰在整个地牢中最少出现次数（null = 不限制） */
    public final Integer minCount;
    /** 该装饰在整个地牢中最多出现次数（null = 不限制） */
    public final Integer maxCount;

    public DecorationConfig(String id, String structure, double probability, List<Pos3> positions, boolean replace, List<String> conflicts, List<String> requires) {
        this(id, structure, probability, positions, replace, conflicts, requires, null, null);
    }

    public DecorationConfig(String id, String structure, double probability, List<Pos3> positions, boolean replace, List<String> conflicts, List<String> requires,
                            Integer minCount, Integer maxCount) {
        this.id = id; this.structure = structure; this.probability = probability;
        this.positions = positions; this.replace = replace;
        this.conflicts = conflicts != null ? conflicts : List.of();
        this.requires = requires != null ? requires : List.of();
        this.minCount = minCount;
        this.maxCount = maxCount;
    }
}
public static class BlockEntityPlacement {
    public final int x, y, z;
    public final String data; // Base64

    public BlockEntityPlacement(int x, int y, int z, String data) {
        this.x = x; this.y = y; this.z = z;
        this.data = data;
    }
}
}