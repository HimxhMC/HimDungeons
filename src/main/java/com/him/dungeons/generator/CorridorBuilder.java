package com.him.dungeons.generator;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.schematic.NbtSchematic;
import com.him.dungeons.schematic.SpongeSchematicReader;
import com.him.dungeons.util.AABBUtil;
import com.him.dungeons.util.BlockDataRotator;
import com.him.dungeons.util.Pos3;
import com.him.dungeons.util.ResourceUtil;
import com.him.dungeons.util.TransformUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CorridorBuilder {

    public static final List<String> THEMES = List.of(
            "stone", "mossy", "deepslate", "nether", "end", "custom", "schematic");

    private static final Map<String, String[]> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("stone", new String[]{
                "minecraft:stone_bricks", "minecraft:stone_bricks",
                "minecraft:stone_bricks", "minecraft:lantern"});
        PRESETS.put("mossy", new String[]{
                "minecraft:mossy_stone_bricks", "minecraft:mossy_stone_bricks",
                "minecraft:stone_bricks", "minecraft:lantern"});
        PRESETS.put("deepslate", new String[]{
                "minecraft:deepslate_tiles", "minecraft:deepslate_bricks",
                "minecraft:deepslate_tiles", "minecraft:soul_lantern"});
        PRESETS.put("nether", new String[]{
                "minecraft:nether_bricks", "minecraft:nether_bricks",
                "minecraft:nether_bricks", "minecraft:shroomlight"});
        PRESETS.put("end", new String[]{
                "minecraft:end_stone_bricks", "minecraft:end_stone_bricks",
                "minecraft:purpur_block", "minecraft:sea_lantern"});
        PRESETS.put("custom", new String[]{
                "minecraft:stone_bricks", "minecraft:stone_bricks",
                "minecraft:stone_bricks", "minecraft:lantern"});
    }

    private final HimDungeons plugin;
    private final String dungeonName;
    private final boolean corridorEnabled;
    private final boolean deadEndFix;
    private final String theme;
    private final int maxDistance;
    private final int height;
    private final int lightInterval;
    private final BlockData floor;
    private final BlockData wall;
    private final BlockData ceiling;
    private final BlockData light;
    private final NbtSchematic tile;
    private final int centerX;
    private final int latHalf;
    private final int styleHeight;

    public CorridorBuilder(HimDungeons plugin, String dungeonName, FileConfiguration config) {
        this.plugin = plugin;
        this.dungeonName = dungeonName;
        ConfigurationSection root = config == null ? null : config.getConfigurationSection("dungeonInstance");
        this.deadEndFix = root != null && root.getBoolean("deadEndFix", false);
        ConfigurationSection sec = root == null ? null : root.getConfigurationSection("corridor");
        this.corridorEnabled = sec != null && sec.getBoolean("enabled", false);
        String themeVal = sec == null ? "stone" : sec.getString("theme", "stone");
        String lower = themeVal == null ? "stone" : themeVal.trim().toLowerCase();
        this.theme = THEMES.contains(lower) ? lower : "stone";
        this.maxDistance = Math.max(1, sec == null ? 64 : sec.getInt("maxDistance", 64));
        this.height = Math.max(2, Math.min(8, sec == null ? 3 : sec.getInt("height", 3)));
        this.lightInterval = Math.max(1, sec == null ? 6 : sec.getInt("lightInterval", 6));

        String[] preset = PRESETS.getOrDefault(this.theme, PRESETS.get("stone"));
        String floorStr = pick(sec, "floor", preset[0]);
        String wallStr = pick(sec, "wall", preset[1]);
        String ceilingStr = pick(sec, "ceiling", preset[2]);
        String lightStr = pick(sec, "light", preset[3]);
        this.floor = parseBlock(floorStr, preset[0]);
        this.wall = parseBlock(wallStr, preset[1]);
        this.ceiling = parseBlock(ceilingStr, preset[2]);
        this.light = parseBlock(lightStr, preset[3]);

        NbtSchematic loaded = null;
        String schemPath = sec == null ? null : sec.getString("schematic", "");
        if (corridorEnabled && schemPath != null && !schemPath.trim().isEmpty()) {
            File file = ResourceUtil.getCorridorSchematic(dungeonName, schemPath.trim());
            if (file != null) loaded = SpongeSchematicReader.read(file, 0);
            if (loaded == null) {
                plugin.getLogger().warning("[走廊] 无法读取样式原理图: "
                        + schemPath + "（相对目录 " + dungeonName + "/corridors/）");
            }
        }
        this.tile = loaded;
        if (tile != null && tile.width > 0 && tile.height > 0 && tile.length > 0) {
            this.centerX = tile.width / 2;
            this.latHalf = Math.max(centerX, tile.width - 1 - centerX);
            this.styleHeight = tile.height;
        } else {
            this.centerX = 0;
            this.latHalf = 1;
            this.styleHeight = height + 2;
        }
    }

    public static String cycleTheme(String cur) {
        int idx = cur == null ? -1 : THEMES.indexOf(cur.toLowerCase());
        return THEMES.get((idx + 1) % THEMES.size());
    }

    private String pick(ConfigurationSection sec, String key, String fallback) {
        if (sec == null) return fallback;
        String v = sec.getString(key, "");
        if (v == null || v.trim().isEmpty()) return fallback;
        return v.trim();
    }

    private BlockData parseBlock(String value, String fallback) {
        try {
            return Bukkit.createBlockData(value);
        } catch (Exception e) {
            plugin.getLogger().warning("[走廊] 无效的方块写法: " + value + "，回退为 " + fallback);
            try {
                return Bukkit.createBlockData(fallback);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    public boolean isCorridorEnabled() {
        return corridorEnabled;
    }

    public boolean isDeadEndFixEnabled() {
        return deadEndFix;
    }

    public int maxDistance() {
        return maxDistance;
    }

    public String theme() {
        return theme;
    }

    public static final class ConnectionPlan {
        public final Map<Pos3, BlockData> blocks;
        public final List<AABBUtil.AABB> footprints;

        ConnectionPlan(Map<Pos3, BlockData> blocks, List<AABBUtil.AABB> footprints) {
            this.blocks = blocks;
            this.footprints = footprints;
        }
    }

    /**
     * 尝试连接两扇门（支持水平门与 y+/y- 垂直门）。
     *
     * <p>走廊以门中心线逐格生成：水平走廊为单格宽通道，垂直段为 1x1 竖井（自动挂梯子），
     * 再按格子邻接关系自动补墙，因此直线、L 形、带竖井的折线在拐角处都连通，不会堵门或漏风。
     * 房间自身包围盒内的方块一律不写入，保证门洞不会被走廊墙封死。</p>
     *
     * <p>门方向语义：{@code pA} 朝 {@code fA} 的门外一格出发，最终到达
     * {@code pB + fB}，且不会从门格方向穿入/穿出。</p>
     *
     * @param roomA 门 A 所属房间包围盒（其内方块不写入，可为 null）
     * @param roomB 门 B 所属房间包围盒（其内方块不写入，可为 null）
     * @param blockers 障碍（其它房间包围盒）
     */
    public ConnectionPlan buildConnection(Pos3 pA, String fA, Pos3 pB, String fB,
                                          AABBUtil.AABB roomA, AABBUtil.AABB roomB,
                                          List<AABBUtil.AABB> blockers,
                                          List<AABBUtil.AABB> existingCorridors) {
        Vector va = TransformUtil.facingToVector(fA);
        Vector vb = TransformUtil.facingToVector(fB);
        int ax = (int) Math.round(va.getX());
        int ay = (int) Math.round(va.getY());
        int az = (int) Math.round(va.getZ());
        int bx = (int) Math.round(vb.getX());
        int by = (int) Math.round(vb.getY());
        int bz = (int) Math.round(vb.getZ());
        if (Math.abs(ax) + Math.abs(ay) + Math.abs(az) != 1) return null;
        if (Math.abs(bx) + Math.abs(by) + Math.abs(bz) != 1) return null;

        int sx = pA.x + ax, sy = pA.y + ay, sz = pA.z + az;
        int ex = pB.x + bx, ey = pB.y + by, ez = pB.z + bz;

        List<AABBUtil.AABB> protectedRooms = new ArrayList<>(2);
        if (roomA != null) protectedRooms.add(roomA);
        if (roomB != null) protectedRooms.add(roomB);

        // 只清除门洞本身的方块，而不是整个房间包围盒——
        // 不规则房间的包围盒远大于真实房间，按包围盒剔除会让贴着房间边缘的走廊缺一面墙。
        Set<Pos3> doorClear = new HashSet<>();
        doorClear.addAll(doorClearance(pA, ay));
        doorClear.addAll(doorClearance(pB, by));

        List<List<int[]>> routes = buildRoutes(sx, sy, sz, ex, ey, ez,
                ax, ay, az, bx, by, bz, roomA, roomB);
        for (List<int[]> path : routes) {
            if (path == null || path.isEmpty() || path.size() > maxDistance) continue;
            if (!isValidPath(path, protectedRooms, pA, pB, ax, ay, az, bx, by, bz)) continue;

            List<AABBUtil.AABB> footprints = buildFootprints(path);
            boolean blocked = false;
            for (AABBUtil.AABB rect : footprints) {
                for (AABBUtil.AABB b : blockers) {
                    if (AABBUtil.AABB.overlaps(rect, b)) {
                        blocked = true;
                        break;
                    }
                }
                if (blocked) break;
                for (AABBUtil.AABB c : existingCorridors) {
                    if (AABBUtil.AABB.overlaps(rect, c)) {
                        blocked = true;
                        break;
                    }
                }
                if (blocked) break;
            }
            if (blocked) continue;

            Map<Pos3, BlockData> blocks;
            if (tile != null && !hasVerticalStep(path) && ay == 0 && by == 0) {
                blocks = stampSchematic(path, doorClear);
            } else {
                blocks = stampStyled(path, doorClear, ay == 0, by == 0);
            }
            return new ConnectionPlan(blocks, footprints);
        }
        return null;
    }

    /**
     * 垂直门（y-/y+）允许的水平走廊层：必须在所属房间之外，避免走廊净空/外壳穿进房间。
     * y-：走廊天花板（L+height）不高于房间最低层；y+：走廊地板（L-1）不低于房间最高层。
     * 水平门直接使用门外的立足层。
     */
    private int endpointLevel(AABBUtil.AABB room, int sy, int ay) {
        if (ay == 0) return sy;
        if (ay < 0) {
            int minY = room != null ? (int) Math.floor(room.minY) : sy + 1;
            return Math.min(sy, minY - height);
        }
        int maxY = room != null ? (int) Math.ceil(room.maxY) : sy;
        return Math.max(sy, maxY);
    }

    /**
     * 生成候选中心线（门格外到门格外的正交折线）。
     * 垂直门会先在门列生成竖井，延伸到安全水平层；
     * 两端垂直门同向时统一取更低/更高的公共层，再以 L 形水平段连接。
     */
    private List<List<int[]>> buildRoutes(int sx, int sy, int sz,
                                          int ex, int ey, int ez,
                                          int ax, int ay, int az,
                                          int bx, int by, int bz,
                                          AABBUtil.AABB roomA, AABBUtil.AABB roomB) {
        List<List<int[]>> routes = new ArrayList<>();
        int levelA = endpointLevel(roomA, sy, ay);
        int levelB = endpointLevel(roomB, ey, by);
        if (ay != 0 && by != 0 && Integer.signum(ay) == Integer.signum(by)) {
            if (ay < 0) {
                int common = Math.min(levelA, levelB);
                levelA = common;
                levelB = common;
            } else {
                int common = Math.max(levelA, levelB);
                levelA = common;
                levelB = common;
            }
        }
        Set<Long> seenCols = new HashSet<>();
        List<int[]> cols = new ArrayList<>();
        int[][] baseCols = {
                {sx, sz}, {ex, ez}, {sx, ez}, {ex, sz},
                {sx + 1, sz}, {sx - 1, sz}, {sx, sz + 1}, {sx, sz - 1},
                {ex + 1, ez}, {ex - 1, ez}, {ex, ez + 1}, {ex, ez - 1}
        };
        for (int[] col : baseCols) {
            long k = (((long) col[0]) << 32) ^ (col[1] & 0xffffffffL);
            if (seenCols.add(k)) cols.add(col);
        }
        for (int[] col : cols) {
            List<List<int[]>> firstLegs = horizontalLs(sx, sz, col[0], col[1], levelA);
            List<List<int[]>> lastLegs = horizontalLs(col[0], col[1], ex, ez, levelB);
            for (List<int[]> l1 : firstLegs) {
                for (List<int[]> l3 : lastLegs) {
                    List<int[]> combined = new ArrayList<>();
                    // 起始竖井：sA → (sx, levelA, sz)
                    int stepA = Integer.signum(levelA - sy);
                    for (int y = sy; ; y += stepA) {
                        combined.add(new int[]{sx, y, sz});
                        if (y == levelA) break;
                    }
                    // 第一段水平（跳过与竖井末端重复的起点）
                    for (int i = 1; i < l1.size(); i++) {
                        int[] c = l1.get(i);
                        combined.add(new int[]{c[0], c[1], c[2]});
                    }
                    // 中间竖井：levelA → levelB（仅两层不同时）
                    int stepM = Integer.signum(levelB - levelA);
                    if (stepM != 0) {
                        for (int y = levelA + stepM; y != levelB + stepM; y += stepM) {
                            combined.add(new int[]{col[0], y, col[1]});
                        }
                    }
                    // 第二段水平（跳过与竖井末端重复的起点）
                    for (int i = 1; i < l3.size(); i++) {
                        int[] c = l3.get(i);
                        combined.add(new int[]{c[0], c[1], c[2]});
                    }
                    // 末端竖井：(ex, levelB, ez) → sB
                    int stepB = Integer.signum(ey - levelB);
                    if (stepB != 0) {
                        for (int y = levelB + stepB; ; y += stepB) {
                            combined.add(new int[]{ex, y, ez});
                            if (y == ey) break;
                        }
                    }
                    dedupeConsecutive(combined);
                    routes.add(combined);
                }
            }
        }
        if (routes.isEmpty()) {
            List<int[]> single = new ArrayList<>();
            single.add(new int[]{sx, sy, sz});
            routes.add(single);
        }
        routes.sort(Comparator.comparingInt(this::pathBends));
        return routes;
    }

    private int pathBends(List<int[]> path) {
        int bends = 0;
        int px = 0, py = 0, pz = 0;
        boolean hasPrev = false;
        for (int i = 1; i < path.size(); i++) {
            int dx = Integer.signum(path.get(i)[0] - path.get(i - 1)[0]);
            int dy = Integer.signum(path.get(i)[1] - path.get(i - 1)[1]);
            int dz = Integer.signum(path.get(i)[2] - path.get(i - 1)[2]);
            if (hasPrev && (dx != px || dy != py || dz != pz)) bends++;
            px = dx;
            py = dy;
            pz = dz;
            hasPrev = true;
        }
        return bends;
    }

    private boolean isValidPath(List<int[]> path, List<AABBUtil.AABB> protectedRooms,
                                Pos3 pA, Pos3 pB,
                                int ax, int ay, int az, int bx, int by, int bz) {
        boolean aHoriz = (ay == 0);
        boolean bHoriz = (by == 0);
        for (int[] c : path) {
            if (c[0] == pA.x && c[1] == pA.y && c[2] == pA.z) return false;
            if (c[0] == pB.x && c[1] == pB.y && c[2] == pB.z) return false;
            if (insideRooms(c[0], c[1], c[2], protectedRooms)) return false;
        }
        for (int i = 1; i < path.size(); i++) {
            int dx = path.get(i)[0] - path.get(i - 1)[0];
            int dy = path.get(i)[1] - path.get(i - 1)[1];
            int dz = path.get(i)[2] - path.get(i - 1)[2];
            if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return false;
        }
        if (path.size() >= 2) {
            int[] s0 = path.get(0), s1 = path.get(1);
            int fdx = s1[0] - s0[0], fdy = s1[1] - s0[1], fdz = s1[2] - s0[2];
            if (fdx == -ax && fdy == -ay && fdz == -az) return false;
            if (aHoriz && fdy != 0) return false;

            int[] e0 = path.get(path.size() - 2), e1 = path.get(path.size() - 1);
            int ldx = e1[0] - e0[0], ldy = e1[1] - e0[1], ldz = e1[2] - e0[2];
            if (ldx == bx && ldy == by && ldz == bz) return false;
            if (bHoriz && ldy != 0) return false;
        }
        return true;
    }

    private List<AABBUtil.AABB> buildFootprints(List<int[]> path) {
        List<AABBUtil.AABB> out = new ArrayList<>(path.size());
        for (int i = 0; i < path.size(); i++) {
            int[] c = path.get(i);
            boolean h = path.size() == 1;
            boolean v = false;
            if (i > 0) {
                int[] q = path.get(i - 1);
                if (q[1] == c[1] && Math.abs(q[0] - c[0]) + Math.abs(q[2] - c[2]) == 1) h = true;
                if (q[0] == c[0] && q[2] == c[2] && Math.abs(q[1] - c[1]) == 1) v = true;
            }
            if (i + 1 < path.size()) {
                int[] q = path.get(i + 1);
                if (q[1] == c[1] && Math.abs(q[0] - c[0]) + Math.abs(q[2] - c[2]) == 1) h = true;
                if (q[0] == c[0] && q[2] == c[2] && Math.abs(q[1] - c[1]) == 1) v = true;
            }
            if (h) {
                out.add(tileAabb(c[0], c[2], c[1] - 1));
            } else if (v) {
                out.add(new AABBUtil.AABB(
                        c[0] - latHalf, c[1], c[2] - latHalf,
                        c[0] + latHalf + 1, c[1] + 1, c[2] + latHalf + 1));
            } else {
                out.add(tileAabb(c[0], c[2], c[1] - 1));
            }
        }
        return out;
    }

    private static boolean hasVerticalStep(List<int[]> path) {
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i)[1] != path.get(i - 1)[1]) return true;
        }
        return false;
    }

    /** 两个水平 L 形候选（先 x 后 z / 先 z 后 x），单格时只返回一个 */
    private List<List<int[]>> horizontalLs(int x1, int z1, int x2, int z2, int y) {
        List<List<int[]>> out = new ArrayList<>();
        int[][] corners = {{x2, z1}, {x1, z2}};
        for (int[] c : corners) {
            List<int[]> p = new ArrayList<>();
            addLine2D(p, x1, z1, c[0], c[1], y);
            addLine2D(p, c[0], c[1], x2, z2, y);
            dedupeConsecutive(p);
            boolean dup = false;
            for (List<int[]> e : out) {
                if (sameCells(e, p)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) out.add(p);
        }
        return out;
    }

    private static void addLine2D(List<int[]> out, int x1, int z1, int x2, int z2, int y) {
        int dx = Integer.signum(x2 - x1);
        int dz = Integer.signum(z2 - z1);
        int x = x1, z = z1;
        out.add(new int[]{x, y, z});
        while (x != x2 || z != z2) {
            x += dx;
            z += dz;
            out.add(new int[]{x, y, z});
        }
    }

    private static void dedupeConsecutive(List<int[]> list) {
        for (int i = list.size() - 1; i > 0; i--) {
            int[] a = list.get(i - 1);
            int[] b = list.get(i);
            if (a[0] == b[0] && a[1] == b[1] && a[2] == b[2]) list.remove(i);
        }
    }

    private static boolean sameCells(List<int[]> a, List<int[]> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i)[0] != b.get(i)[0] || a.get(i)[1] != b.get(i)[1]
                    || a.get(i)[2] != b.get(i)[2]) return false;
        }
        return true;
    }

    private static long key(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
    }

    private AABBUtil.AABB tileAabb(int cx, int cz, int y0) {
        return new AABBUtil.AABB(
                cx - latHalf, y0, cz - latHalf,
                cx + latHalf + 1, y0 + styleHeight, cz + latHalf + 1);
    }

    private static boolean insideRooms(int x, int y, int z, List<AABBUtil.AABB> rooms) {
        if (rooms == null) return false;
        for (AABBUtil.AABB a : rooms) {
            if (a == null) continue;
            if (x >= a.minX && x < a.maxX
                    && y >= a.minY && y < a.maxY
                    && z >= a.minZ && z < a.maxZ) return true;
        }
        return false;
    }

    private static boolean insideRooms(Pos3 p, List<AABBUtil.AABB> rooms) {
        return insideRooms(p.x, p.y, p.z, rooms);
    }

    /**
     * 门洞净空：需要从走廊方块中剔除的格子，避免走廊侧墙/天花板把门封死。
     * 水平门通常是 2 格高的开口（门格 + 上方一格）；垂直门（地板/天花板的洞）只需门格本身。
     * 不涉及房间包围盒，因此不规则房间贴着边缘的走廊墙仍会正常生成。
     */
    private static Set<Pos3> doorClearance(Pos3 p, int fy) {
        Set<Pos3> s = new HashSet<>();
        s.add(p);
        if (fy == 0) {
            s.add(new Pos3(p.x, p.y + 1, p.z));
        }
        return s;
    }

    /**
     * 通用样式生成：先求出整条走廊的“开放空间”（水平段按 height 展开，垂直段 1x1 竖井，
     * 水平门端点补足 height 净高），再对开放空间的 26 邻域做外壳（地板/天花板/墙）。
     * 任何朝外的面都一定被封住，因此转弯、竖井、门洞衔接处都不会漏风。
     * 只清除两端门洞本身的方块（{@code doorClear}），不再按房间包围盒整块剔除，
     * 这样贴着不规则房间边缘的走廊仍能正常封墙。
     */
    private Map<Pos3, BlockData> stampStyled(List<int[]> path, Set<Pos3> doorClear,
                                             boolean startHoriz, boolean endHoriz) {
        int n = path.size();
        Set<Pos3> center = new HashSet<>();
        for (int[] c : path) center.add(new Pos3(c[0], c[1], c[2]));

        Set<Pos3> horiz = new HashSet<>();
        Set<Pos3> vert = new HashSet<>();
        for (int i = 0; i < n; i++) {
            int[] c = path.get(i);
            boolean h = (n == 1);
            boolean v = false;
            if (i > 0) {
                int[] q = path.get(i - 1);
                if (q[1] == c[1] && Math.abs(q[0] - c[0]) + Math.abs(q[2] - c[2]) == 1) h = true;
                if (q[0] == c[0] && q[2] == c[2] && Math.abs(q[1] - c[1]) == 1) v = true;
            }
            if (i + 1 < n) {
                int[] q = path.get(i + 1);
                if (q[1] == c[1] && Math.abs(q[0] - c[0]) + Math.abs(q[2] - c[2]) == 1) h = true;
                if (q[0] == c[0] && q[2] == c[2] && Math.abs(q[1] - c[1]) == 1) v = true;
            }
            Pos3 p = new Pos3(c[0], c[1], c[2]);
            if (h) horiz.add(p);
            if (v) vert.add(p);
        }

        Set<Pos3> open = new LinkedHashSet<>();
        for (Pos3 p : horiz) {
            for (int k = 0; k < height; k++) open.add(new Pos3(p.x, p.y + k, p.z));
        }
        for (Pos3 p : vert) open.add(p);
        // 水平门端点：即使路线立即垂直转折，入口/出口也要有整段净高供玩家钻入
        if (n > 0) {
            if (startHoriz) {
                int[] c = path.get(0);
                for (int k = 0; k < height; k++) open.add(new Pos3(c[0], c[1] + k, c[2]));
            }
            if (endHoriz) {
                int[] c = path.get(n - 1);
                for (int k = 0; k < height; k++) open.add(new Pos3(c[0], c[1] + k, c[2]));
            }
        }

        Map<Pos3, BlockData> out = new LinkedHashMap<>();
        Set<Pos3> shell = new LinkedHashSet<>();
        for (Pos3 o : open) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        Pos3 s = new Pos3(o.x + dx, o.y + dy, o.z + dz);
                        if (open.contains(s)) continue;
                        shell.add(s);
                    }
                }
            }
        }
        int[][] dirs4 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (Pos3 s : shell) {
            boolean sideAdj = false;
            for (int[] d : dirs4) {
                if (open.contains(new Pos3(s.x + d[0], s.y, s.z + d[1]))) {
                    sideAdj = true;
                    break;
                }
            }
            BlockData data;
            if (sideAdj) {
                data = wall;
            } else if (open.contains(new Pos3(s.x, s.y + 1, s.z))) {
                data = floor;
            } else if (open.contains(new Pos3(s.x, s.y - 1, s.z))) {
                data = ceiling;
            } else {
                data = wall;
            }
            if (data != null) out.put(s, data);
        }

        if (!vert.isEmpty() && wall != null) {
            placeLadders(out, vert, horiz, open, doorClear);
        }

        if (light != null && !horiz.isEmpty()) {
            boolean hanging = light.getMaterial() == Material.LANTERN
                    || light.getMaterial() == Material.SOUL_LANTERN;
            for (int i = 0; i < n; i++) {
                if (i % lightInterval != 0) continue;
                int[] c = path.get(i);
                Pos3 cp = new Pos3(c[0], c[1], c[2]);
                if (!horiz.contains(cp)) continue;
                Pos3 lp = (hanging && height >= 3)
                        ? new Pos3(c[0], c[1] + height - 1, c[2])
                        : new Pos3(c[0], c[1] + height, c[2]);
                if (center.contains(lp) || doorClear.contains(lp)) continue;
                if (hanging && height >= 3) {
                    BlockData ld = light.clone();
                    if (ld instanceof org.bukkit.block.data.type.Lantern lan) lan.setHanging(true);
                    out.put(lp, ld);
                } else {
                    out.put(lp, light);
                }
            }
        }
        if (!doorClear.isEmpty()) out.keySet().removeAll(doorClear);
        return out;
    }

    private void placeLadders(Map<Pos3, BlockData> out, Set<Pos3> vert, Set<Pos3> horiz,
                              Set<Pos3> open, Set<Pos3> doorClear) {
        List<Pos3> ladderCells = new ArrayList<>();
        for (Pos3 p : vert) {
            if (!horiz.contains(p)) ladderCells.add(p);
        }
        if (ladderCells.isEmpty()) return;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[] chosen = null;
        for (int[] d : dirs) {
            boolean ok = true;
            for (Pos3 p : ladderCells) {
                Pos3 n = new Pos3(p.x + d[0], p.y, p.z + d[1]);
                if (open.contains(n) || doorClear.contains(n) || !out.containsKey(n)) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                chosen = d;
                break;
            }
        }
        if (chosen == null) return;
        BlockFace support = chosen[0] == 1 ? BlockFace.EAST
                : chosen[0] == -1 ? BlockFace.WEST
                : chosen[1] == 1 ? BlockFace.SOUTH : BlockFace.NORTH;
        BlockData ladder = Bukkit.createBlockData(Material.LADDER);
        if (ladder instanceof org.bukkit.block.data.Directional d) {
            d.setFacing(support.getOppositeFace());
        }
        for (Pos3 p : ladderCells) {
            if (doorClear.contains(p)) continue;
            out.put(p, ladder);
        }
    }

    /**
     * 原理图样式（仅水平路线）：沿中心线逐格叠加 tile 的一个 z 切片（横截面），
     * 方向跟随该格前进方向。tile 的 z 维按格子序号循环。
     */
    private Map<Pos3, BlockData> stampSchematic(List<int[]> path, Set<Pos3> doorClear) {
        Map<Pos3, BlockData> out = new LinkedHashMap<>();
        if (path.isEmpty()) return out;
        int y0 = path.get(0)[1] - 1;
        for (int i = 0; i < path.size(); i++) {
            int[] cur = path.get(i);
            int fx = 0, fz = 0;
            int[] nb = i + 1 < path.size() ? path.get(i + 1) : (i > 0 ? path.get(i - 1) : null);
            if (nb != null) {
                fx = nb[0] - cur[0];
                fz = nb[2] - cur[2];
            }
            int rot = rotFor(fx, fz);
            int tz = i % tile.length;
            for (int tx = 0; tx < tile.width; tx++) {
                int lx = tx - centerX;
                for (int ty = 0; ty < tile.height; ty++) {
                    BlockData d = tile.getBlockData(tx, ty, tz);
                    if (d == null || d.getMaterial().isAir()) continue;
                    int[] p = rotate(lx, ty, rot);
                    out.put(new Pos3(cur[0] + p[0], y0 + ty, cur[2] + p[1]),
                            BlockDataRotator.rotate(d, rot));
                }
            }
        }
        if (!doorClear.isEmpty()) {
            out.keySet().removeAll(doorClear);
        }
        return out;
    }

    private static int[] rotate(int lx, int ly, int rot) {
        return switch (((rot % 4) + 4) % 4) {
            case 1 -> new int[]{0, lx};
            case 2 -> new int[]{-lx, 0};
            case 3 -> new int[]{0, -lx};
            default -> new int[]{lx, 0};
        };
    }

    private static int rotFor(int fx, int fz) {
        if (fx == 1) return 3;
        if (fx == -1) return 1;
        if (fz == -1) return 2;
        return 0;
    }

    public boolean sealDoor(Pos3 doorPos, String facing, Map<Pos3, BlockData> blocks) {
        if (wall == null) return false;
        Vector v = TransformUtil.facingToVector(facing);
        int fx = (int) Math.round(v.getX());
        int fy = (int) Math.round(v.getY());
        int fz = (int) Math.round(v.getZ());
        if (Math.abs(fx) + Math.abs(fy) + Math.abs(fz) != 1) return false;
        if (fy != 0) {
            Pos3 p = new Pos3(doorPos.x + fx, doorPos.y + fy, doorPos.z + fz);
            if (blocks.containsKey(p)) return false;
            blocks.put(p, wall);
            return true;
        }
        for (int i = 0; i < height; i++) {
            Pos3 p = new Pos3(doorPos.x + fx, doorPos.y + i, doorPos.z + fz);
            if (blocks.containsKey(p)) return false;
        }
        for (int i = 0; i < height; i++) {
            blocks.put(new Pos3(doorPos.x + fx, doorPos.y + i, doorPos.z + fz), wall);
        }
        return true;
    }
}
