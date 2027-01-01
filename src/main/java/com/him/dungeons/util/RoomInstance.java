package com.him.dungeons.util;

import org.bukkit.Location;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.util.Pos3;

public class RoomInstance {
    public final String roomType;   // 用途：start / normal / boss / fallback
    public final String type;       // 房间身份：combat / treasure / ...
    public final String baseName;
    public final Location anchor;
    public final int rotationTimes;
    public final Pos3 size;
    public final AABBUtil.AABB aabb;
    public final List<YamlDoorUtil.DoorAnchor> doors;
    public final List<Integer> usedDoorIndices;
    public final boolean isFallback;
    public final List<DecorationInstance> activeDecorations = new ArrayList<>();
    public final List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> activeBlockEntities = new ArrayList<>();
    /** 活动 Slimefun 方块（来自 slimefun: 列表，按坐标存 JSON） */
    public final List<com.him.dungeons.generator.RoomConfig.SlimefunPlacement> activeSlimefun = new ArrayList<>();

    // 旧构造（type = roomType，向后兼容）
    public RoomInstance(String roomType, String baseName, Location anchor, int rotationTimes,
                        Pos3 size, AABBUtil.AABB aabb, List<YamlDoorUtil.DoorAnchor> doors) {
        this(roomType, roomType, baseName, anchor, rotationTimes, size, aabb, doors, false);
    }
    public RoomInstance(String roomType, String baseName, Location anchor, int rotationTimes,
                        Pos3 size, AABBUtil.AABB aabb, List<YamlDoorUtil.DoorAnchor> doors,
                        boolean isFallback) {
        this(roomType, roomType, baseName, anchor, rotationTimes, size, aabb, doors, isFallback);
    }

    // 新构造（带 type）
    public RoomInstance(String roomType, String type, String baseName, Location anchor, int rotationTimes,
                        Pos3 size, AABBUtil.AABB aabb, List<YamlDoorUtil.DoorAnchor> doors,
                        boolean isFallback) {
        this.roomType = roomType;
        this.type = type != null ? type : roomType;
        this.baseName = baseName;
        this.anchor = anchor;
        this.rotationTimes = rotationTimes;
        this.size = size;
        this.aabb = aabb;
        this.doors = new ArrayList<>(doors);
        this.usedDoorIndices = new ArrayList<>();
        this.isFallback = isFallback;
    }

public List<Integer> getAvailableDoorIndices() {
    List<Integer> available = new ArrayList<>();
    for (int i = 0; i < doors.size(); i++) {
        if (!usedDoorIndices.contains(i)) available.add(i);
    }
    return available;
}

    public void markDoorUsed(int idx) {
        if (!usedDoorIndices.contains(idx)) usedDoorIndices.add(idx);
    }

    /** 撤销一个已用门（用于前瞻回溯时释放门资源） */
    public void unmarkDoor(int idx) {
        usedDoorIndices.remove(Integer.valueOf(idx));
    }
public static class DecorationInstance {
  public final File file;
  public final Pos3 offset;
  public final boolean replace;
  public final int rotationTimes;
  /** 装饰同名 .yml 里的原版方块实体 */
  public final List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities;
  /** 装饰同名 .yml 里的 Slimefun 列表 */
  public final List<com.him.dungeons.generator.RoomConfig.SlimefunPlacement> slimefun;
  /** 全局计数键（房间配置里的装饰 structure），用于地牢级 min/max 计数与回溯撤销 */
  public final String countKey;

  public DecorationInstance(File file, Pos3 offset, boolean replace, int rotationTimes) {
    this(file, offset, replace, rotationTimes, null, null, null);
  }

  public DecorationInstance(File file, Pos3 offset, boolean replace, int rotationTimes,
                            List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities,
                            List<com.him.dungeons.generator.RoomConfig.SlimefunPlacement> slimefun) {
    this(file, offset, replace, rotationTimes, blockEntities, slimefun, null);
  }

  public DecorationInstance(File file, Pos3 offset, boolean replace, int rotationTimes,
                            List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities,
                            List<com.him.dungeons.generator.RoomConfig.SlimefunPlacement> slimefun,
                            String countKey) {
    this.file = file; this.offset = offset; this.replace = replace; this.rotationTimes = rotationTimes;
    this.blockEntities = blockEntities != null ? blockEntities : List.of();
    this.slimefun = slimefun != null ? slimefun : List.of();
    this.countKey = countKey != null ? countKey : file.getName();
  }
  }
}