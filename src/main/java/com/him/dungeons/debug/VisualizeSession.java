package com.him.dungeons.debug;

import org.bukkit.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/** 单个玩家的可视化会话，持有当前所有显示实体。 */
public final class VisualizeSession {

    final List<Entity> entities = new ArrayList<>();
    final List<Entity> decoEntities = new ArrayList<>(); // ★ 管理黄框列表

    int lastMinX = Integer.MIN_VALUE, lastMinY = Integer.MIN_VALUE, lastMinZ = Integer.MIN_VALUE;
    int lastMaxX = Integer.MIN_VALUE, lastMaxY = Integer.MIN_VALUE, lastMaxZ = Integer.MIN_VALUE;

    void add(Entity e) { if (e != null) entities.add(e); }
    void addAll(List<? extends Entity> list) { if (list != null) entities.addAll(list); }

    void clear() {
        for (Entity e : entities) {
            if (e != null && e.isValid()) e.remove();
        }
        entities.clear();
        
        clearDeco(); // ★ 同步清理黄框
        
        lastMinX = lastMinY = lastMinZ = Integer.MIN_VALUE;
        lastMaxX = lastMaxY = lastMaxZ = Integer.MIN_VALUE;
    }

    public void clearDeco() {
        for (Entity e : decoEntities) {
            if (e != null && e.isValid()) e.remove();
        }
        decoEntities.clear();
    }
}