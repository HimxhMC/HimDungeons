package com.him.dungeons.gui.editor;

import com.him.dungeons.util.SelectionManager;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EditorSession {

    public final UUID playerId;
    public final Map<String, FileConfiguration> working = new ConcurrentHashMap<>();

    public int anchorX = Integer.MIN_VALUE;
    public int anchorY = Integer.MIN_VALUE;
    public int anchorZ = Integer.MIN_VALUE;
    public boolean editingDecoration = false;
    public int shopListBackTab = 0;
    public int recipeListBackTab = 0;
    
    // ★ 新增：用于进入装饰模式前备份大选区
    public SelectionManager.Selection savedSelection = null;

    public EditorSession(UUID playerId) {
        this.playerId = playerId;
    }

    public void clear() {
        working.clear();
        anchorX = Integer.MIN_VALUE;
        anchorY = Integer.MIN_VALUE;
        anchorZ = Integer.MIN_VALUE;
        editingDecoration = false;
        savedSelection = null;
        shopListBackTab = 0;
        recipeListBackTab = 0;
    }
}