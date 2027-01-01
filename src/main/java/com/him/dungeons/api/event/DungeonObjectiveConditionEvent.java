package com.him.dungeons.api.event;

import com.him.dungeons.api.hook.DungeonContext;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/**
 * 某条附加目标完成（ObjectiveCondition）。
 *
 * <p>由 {@code ObjectiveService} 在条件推进时触发，可用于外部任务 / 计分板联动。</p>
 */
public class DungeonObjectiveConditionEvent extends HimDungeonsEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private final DungeonContext dungeon;
    private final Player player;
    private final int index;
    private final String type;

    public DungeonObjectiveConditionEvent(DungeonContext dungeon, Player player, int index, String type) {
        this.dungeon = dungeon;
        this.player = player;
        this.index = index;
        this.type = type;
    }

    public DungeonContext getDungeon() { return dungeon; }
    public Player getPlayer() { return player; }
    /** 条件序号（从 1 开始） */
    public int getIndex() { return index; }
    /** 条件类型：BREAK / PLACE / INTERACT / ENTITY / RETURN_SPAWN / INVENTORY / BLOCK_STATE */
    public String getType() { return type; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}