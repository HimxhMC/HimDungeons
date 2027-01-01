package com.him.dungeons.schematic;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.util.SelectionManager;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 异步原理图保存器。
 * 替代 WorldEdit 的 saveSchematic。
 */
public final class AsyncSchematicSaver {

    private AsyncSchematicSaver() {}

    /**
     * 异步保存选区为原理图文件。
     *
     * @param selection 选区
     * @param file      目标文件
     * @param version   格式版本（2 或 3）
     * @param callback  完成回调
     */
public static void saveAsync(SelectionManager.Selection selection, File file, int version, Consumer<Boolean> callback) {
    saveAsync(selection, file, version, null, null, callback);
}

public static void saveAsync(SelectionManager.Selection selection, File file, int version, 
                             String dungeonName, String baseName, Consumer<Boolean> callback) {
    // 1. 主线程收集 BlockEntities + 各插件物品（按 provider.configKey 分流）
    java.util.List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities =
            selection.collectBlockEntities();

    java.util.Map<String, java.util.List<Map<String, Object>>> pluginItems = new LinkedHashMap<>();
        org.bukkit.World w = selection.pos1.getWorld();
        for (int x = selection.minX; x <= selection.maxX; x++) {
            for (int y = selection.minY; y <= selection.maxY; y++) {
                for (int z = selection.minZ; z <= selection.maxZ; z++) {
                    org.bukkit.block.Block b = w.getBlockAt(x, y, z);
                    java.util.Map<String, String> r =
                            com.him.dungeons.provider.ProviderRegistry.saveBlock(b);
                    if (r != null) {
                        String key = r.get("key");
                        Map<String, Object> m = new LinkedHashMap<>();
                        // 与 blockEntities 一致，存相对选区原点的坐标
                        m.put("x", x - selection.minX);
                        m.put("y", y - selection.minY);
                        m.put("z", z - selection.minZ);
                        m.put("json", r.get("data"));
                        pluginItems.computeIfAbsent(key, k -> new ArrayList<>()).add(m);
                    }
                }
            }
        }

    // 2. 异步保存 .schem
    Bukkit.getScheduler().runTaskAsynchronously(HimDungeons.getInstance(), () -> {
        NbtSchematic schem = selection.toSchematic();
        boolean success = SpongeSchematicWriter.write(file, schem, version);
        
        if (!success) {
            Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () -> callback.accept(false));
            return;
        }

        // 3. 如果传了 dungeonName 和 baseName，则写入 YAML
        if (dungeonName != null && baseName != null) {
            File ymlFile = new File(file.getParentFile(), baseName + ".yml");
            YamlConfiguration yaml = ymlFile.exists() ? YamlConfiguration.loadConfiguration(ymlFile) : new YamlConfiguration();
            
            List<Map<String, Object>> list = new ArrayList<>();
            for (com.him.dungeons.generator.RoomConfig.BlockEntityPlacement be : blockEntities) {
                // 始终保留原版方块实体：玩家头颅的皮肤、告示牌文字等都依赖它
                // （插件物品的额外数据由下方 pluginItems 单独保存，二者并存）
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("x", be.x);
                map.put("y", be.y);
                map.put("z", be.z);
                map.put("data", be.data);
                list.add(map);
            }
            yaml.set("blockEntities", list);
            for (Map.Entry<String, java.util.List<Map<String, Object>>> e : pluginItems.entrySet()) {
                yaml.set(e.getKey(), e.getValue());
            }
            try {
                yaml.save(ymlFile);
                com.him.dungeons.generator.RoomConfigReader.invalidate(dungeonName);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        Bukkit.getScheduler().runTask(HimDungeons.getInstance(), () -> callback.accept(true));
    });
}
}