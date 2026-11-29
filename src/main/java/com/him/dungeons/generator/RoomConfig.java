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
    public RoomConfig(String baseName, String type, RoomUse use,
                      List<YamlDoorUtil.DoorAnchor> doors,
                      List<Map<String, Object>> chests,
                      Vector spawn, Vector checkpoint ,List<DecorationConfig> decorations ,List<BlockEntityPlacement> blockEntities) {
        this.baseName = baseName;
        this.type = type;
        this.use = use != null ? use : RoomUse.ALL;
        this.doors = doors != null ? doors : List.of();
        this.chests = chests != null ? chests : List.of();
        this.spawn = spawn;
        this.checkpoint = checkpoint;
        this.decorations = decorations != null ? decorations : List.of();
        this.blockEntities = blockEntities != null ? blockEntities : List.of();
    }
public static class DecorationConfig {
    public final String id;
    public final String structure;
    public final double probability;
    public final List<Pos3> positions;
    public final boolean replace;
    public final List<String> conflicts;
    public final List<String> requires;

    public DecorationConfig(String id, String structure, double probability, List<Pos3> positions, boolean replace, List<String> conflicts, List<String> requires) {
        this.id = id; this.structure = structure; this.probability = probability;
        this.positions = positions; this.replace = replace;
        this.conflicts = conflicts != null ? conflicts : List.of();
        this.requires = requires != null ? requires : List.of();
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