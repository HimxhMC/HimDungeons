package com.him.dungeons.util;

import com.him.dungeons.HimDungeons;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

/** 配置版本迁移：为旧配置补齐新增键，不覆盖已有值。 */
public final class ConfigMigrator {

    private static final int TARGET_VERSION = 1;

    private ConfigMigrator() {}

    public static void migrate(HimDungeons plugin) {
        FileConfiguration global = ConfigUtil.getGlobalConfig();
        int current = global.getInt("configVersion", 0);
        if (current < TARGET_VERSION) {
            boolean changed = false;
            changed |= setIfMissing(global, "configVersion", TARGET_VERSION);
            changed |= setIfMissing(global, "language.useClientLocale", false);
            changed |= setIfMissing(global, "keepTestWorld", false);
            changed |= setIfMissing(global, "pasteSpeed", 2000);
            changed |= setIfMissing(global, "entityCleanupInterval", 300);
            changed |= setIfMissing(global, "debugLogToFile", false);
            changed |= setIfMissing(global, "metrics", true);
            changed |= setIfMissing(global, "updateCheck", true);
            changed |= setIfMissing(global, "schematic.readFormat", "auto");
            changed |= setIfMissing(global, "schematic.saveFormat", "sponge_v3");
            if (changed) {
                ConfigUtil.saveGlobalConfig(global);
                if (current > 0) {
                    plugin.getLogger().info(LanguageManager.get("log.config-migrated",
                            "from", current, "to", TARGET_VERSION));
                }
            }
        }

        // 6.3: 编辑器 Dialog 对话框开关（不依赖 configVersion，旧配置也补齐）
        if (setIfMissing(global, "editor.dialog-gui", true)) {
            ConfigUtil.saveGlobalConfig(global);
        }

        File[] dirs = plugin.getDataFolder().listFiles(File::isDirectory);
        if (dirs == null) return;
        for (File dir : dirs) {
            if (!HimDungeons.isDungeonDir(dir)) continue;
            File configFile = new File(dir, "config.yml");
            if (!configFile.exists()) continue;
            FileConfiguration dungeon = YamlConfiguration.loadConfiguration(configFile);
            if (dungeon.getConfigurationSection("dungeonInstance") == null) continue;
            if (addInstanceDefaults(dungeon)) {
                ConfigUtil.saveDungeonConfig(dir.getName(), dungeon);
            }
        }
    }

    private static boolean addInstanceDefaults(FileConfiguration c) {
        boolean changed = false;
        // P0
        changed |= setIfMissing(c, "dungeonInstance.respawnMode", "checkpoint");
        changed |= setIfMissing(c, "dungeonInstance.deathCooldown", 15);
        changed |= setIfMissing(c, "dungeonInstance.playerCooldown", 300);
        changed |= setIfMissing(c, "dungeonInstance.friendlyFire", false);
        changed |= setIfMissing(c, "dungeonInstance.autoPickup", true);
        changed |= setIfMissing(c, "dungeonInstance.teleportInvulnerable", 3);
        changed |= setIfMissing(c, "dungeonInstance.countdownWarn", List.of(300, 180, 60, 30, 10));
        changed |= setIfMissing(c, "dungeonInstance.bossBar", true);
        changed |= setIfMissing(c, "dungeonInstance.partyGlow", true);
        // P1
        changed |= setIfMissing(c, "dungeonInstance.enterTitle", "");
        changed |= setIfMissing(c, "dungeonInstance.leaveTitle", "");
        changed |= setIfMissing(c, "dungeonInstance.roomProgress", true);
        changed |= setIfMissing(c, "dungeonInstance.bossDirection", false);
        changed |= setIfMissing(c, "dungeonInstance.soundVolume", 100);
        changed |= setIfMissing(c, "dungeonInstance.allowSpectatorAfterDeath", true);
        changed |= setIfMissing(c, "dungeonInstance.scaleByPartySize", true);
        changed |= setIfMissing(c, "dungeonInstance.bossHealthMultiplierPerPlayer", 1.5);
        changed |= setIfMissing(c, "dungeonInstance.mobSpawnRate", 1.0);
        changed |= setIfMissing(c, "dungeonInstance.maxMobsPerRoom", 30);
        changed |= setIfMissing(c, "dungeonInstance.timeoutAction", "forceEnd");
        changed |= setIfMissing(c, "dungeonInstance.rewards.firstClearBonus.vault", new HashMap<>());
        changed |= setIfMissing(c, "dungeonInstance.rewards.firstClearBonus.playerPoints", new HashMap<>());
        changed |= setIfMissing(c, "dungeonInstance.rewards.firstClearBonus.consoleCommands", new ArrayList<>());
        changed |= setIfMissing(c, "dungeonInstance.rewards.shareMode", "each");
        changed |= setIfMissing(c, "dungeonInstance.rewards.permissionMultiplier", new HashMap<>());
        changed |= setIfMissing(c, "dungeonInstance.failurePenalty.vault", new HashMap<>());
        changed |= setIfMissing(c, "dungeonInstance.failurePenalty.playerPoints", new HashMap<>());
        changed |= setIfMissing(c, "dungeonInstance.failurePenalty.consoleCommands", new ArrayList<>());
        changed |= setIfMissing(c, "dungeonInstance.stats.trackFastestTime", true);
        // P3
        changed |= setIfMissing(c, "dungeonInstance.roomFog", false);
        changed |= setIfMissing(c, "dungeonInstance.minimap", false);
        changed |= setIfMissing(c, "dungeonInstance.leaderboard", false);
        changed |= setIfMissing(c, "dungeonInstance.bossPhase.enabled", false);
        changed |= setIfMissing(c, "dungeonInstance.bossPhase.phases", new ArrayList<>());
        changed |= setIfMissing(c, "dungeonInstance.lootTable.enabled", false);
        changed |= setIfMissing(c, "dungeonInstance.lootTable.tables", new HashMap<>());
        // 6.3: 旧世界设置字段与 GameRule 重复，迁移到 gameRules 后移除旧键
        changed |= migrateLegacyGameRule(c, "dungeonInstance.keepInventory", "keepInventory");
        changed |= migrateLegacyGameRule(c, "dungeonInstance.advanceTime", "doDaylightCycle");
        changed |= migrateLegacyGameRule(c, "dungeonInstance.allowMobs", "doMobSpawning");
        changed |= migrateObjectiveBus(c);
        return changed;
    }

    private static boolean migrateObjectiveBus(FileConfiguration c) {
        ConfigurationSection obj = c.getConfigurationSection("dungeonInstance.objective");
        if (obj == null) return false;
        boolean legacy = obj.contains("requireBoss") || obj.contains("requireAfterBoss")
                || !obj.contains("conditions");
        if (!legacy) return false;
        List<ObjectiveConfig.Condition> conds = new ArrayList<>(ObjectiveConfig.conditions(c));
        if (!obj.contains("parallel")) {
            boolean seq = obj.contains("order")
                    && "SEQUENTIAL".equalsIgnoreCase(obj.getString("order", "ANY"));
            obj.set("parallel", !seq);
        }
        ObjectiveConfig.setConditions(c, conds);
        return true;
    }

    private static boolean migrateLegacyGameRule(FileConfiguration c, String legacyPath, String rule) {
        if (!c.contains(legacyPath)) return false;
        Object legacy = c.get(legacyPath);
        String target = "dungeonInstance.gameRules." + rule;
        if (!c.contains(target)) {
            c.set(target, legacyRuleValue(legacy));
        }
        c.set(legacyPath, null);
        return true;
    }

    private static boolean legacyRuleValue(Object legacy) {
        if (legacy instanceof Boolean b) return b;
        if (legacy instanceof List<?> list) return !list.isEmpty() && !list.contains("none");
        return Boolean.parseBoolean(String.valueOf(legacy));
    }

    private static boolean setIfMissing(FileConfiguration c, String path, Object def) {
        if (c.contains(path)) return false;
        c.set(path, def);
        return true;
    }
}