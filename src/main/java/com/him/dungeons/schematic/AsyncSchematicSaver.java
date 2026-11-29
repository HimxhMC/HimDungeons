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
    // 1. 主线程收集 BlockEntities
    java.util.List<com.him.dungeons.generator.RoomConfig.BlockEntityPlacement> blockEntities = 
            selection.collectBlockEntities();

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
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("x", be.x);
                map.put("y", be.y);
                map.put("z", be.z);
                map.put("data", be.data);
                list.add(map);
            }
            yaml.set("blockEntities", list);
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