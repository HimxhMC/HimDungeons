package com.him.dungeons.service;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 地牢自带队伍系统（不依赖 Parties 插件）。
 *
 * <p>支持：加入 / 退出 / 踢人 / 转让队长 / 队长离开自动迁移 / 队伍状态查询。
 * 队长退出时自动转让给最早加入的成员；队伍空了就地牢自动结束，避免卡副本。</p>
 */
public final class PartyService {

    public static final class Party {
        public final UUID id = UUID.randomUUID();
        public UUID leader;
        public final Set<UUID> members = new LinkedHashSet<>();
        public volatile String dungeonWorld;
        public volatile long createdAt = System.currentTimeMillis();

        public boolean isLeader(UUID u) { return leader != null && leader.equals(u); }
        public int size() { return members.size(); }
    }

    private final HimDungeons plugin;
    private final Map<UUID, Party> byPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Party> byId = new ConcurrentHashMap<>();

    public PartyService(HimDungeons plugin) { this.plugin = plugin; }

    public Party partyOf(UUID u) { return byPlayer.get(u); }
    public Party byId(UUID id) { return byId.get(id); }

    /** 创建 / 加入 */
    public boolean join(Player p) {
        Party cur = byPlayer.get(p.getUniqueId());
        if (cur != null) { MessageUtil.sendError(p, "party.already"); return false; }
        Party party = new Party();
        party.leader = p.getUniqueId();
        party.members.add(p.getUniqueId());
        byId.put(party.id, party);
        byPlayer.put(p.getUniqueId(), party);
        MessageUtil.sendMessage(p, "party.created");
        return true;
    }

    /** 邀请加入（队长操作） */
    public boolean invite(Player leader, Player target) {
        Party party = byPlayer.get(leader.getUniqueId());
        if (party == null) { MessageUtil.sendError(leader, "party.no-party"); return false; }
        if (!party.isLeader(leader.getUniqueId())) { MessageUtil.sendError(leader, "party.not-leader"); return false; }
        if (byPlayer.containsKey(target.getUniqueId())) {
            MessageUtil.sendError(leader, "party.target-in-party", "player", target.getName());
            return false;
        }
        party.members.add(target.getUniqueId());
        byPlayer.put(target.getUniqueId(), party);
        MessageUtil.sendMessage(target, "party.joined", "leader", leader.getName());
        MessageUtil.sendMessage(leader, "party.invite-ok", "player", target.getName());
        return true;
    }

    /** 退出（队长退出 = 转让） */
    public boolean leave(Player p) {
        Party party = byPlayer.get(p.getUniqueId());
        if (party == null) { MessageUtil.sendError(p, "party.no-party"); return false; }
        removeMember(party, p.getUniqueId(), true);
        MessageUtil.sendMessage(p, "party.left");
        return true;
    }

    /** 踢人（仅队长） */
    public boolean kick(Player leader, Player target) {
        Party party = byPlayer.get(leader.getUniqueId());
        if (party == null) { MessageUtil.sendError(leader, "party.no-party"); return false; }
        if (!party.isLeader(leader.getUniqueId())) { MessageUtil.sendError(leader, "party.not-leader"); return false; }
        if (party.isLeader(target.getUniqueId())) { MessageUtil.sendError(leader, "party.kick-leader"); return false; }
        removeMember(party, target.getUniqueId(), true);
        MessageUtil.sendMessage(leader, "party.kicked", "player", target.getName());
        Player t = Bukkit.getPlayer(target.getUniqueId());
        if (t != null) MessageUtil.sendMessage(t, "party.kicked-by", "leader", leader.getName());
        return true;
    }

    /** 转让队长 */
    public boolean transfer(Player leader, Player target) {
        Party party = byPlayer.get(leader.getUniqueId());
        if (party == null) { MessageUtil.sendError(leader, "party.no-party"); return false; }
        if (!party.isLeader(leader.getUniqueId())) { MessageUtil.sendError(leader, "party.not-leader"); return false; }
        if (!party.members.contains(target.getUniqueId())) {
            MessageUtil.sendError(leader, "party.not-member", "player", target.getName());
            return false;
        }
        party.leader = target.getUniqueId();
        MessageUtil.sendMessage(leader, "party.transferred", "player", target.getName());
        MessageUtil.sendMessage(target, "party.leader-now");
        return true;
    }

    /** 移除成员；leader 离开时自动转让，空队自动清理 */
    private void removeMember(Party party, UUID id, boolean notify) {
        party.members.remove(id);
        byPlayer.remove(id);
        if (party.members.isEmpty()) {
            byId.remove(party.id);
            if (party.dungeonWorld != null && plugin.getDungeonInstanceByWorld(party.dungeonWorld) != null) {
                plugin.forceFinishDungeon(plugin.getDungeonInstanceByWorld(party.dungeonWorld));
            }
            return;
        }
        if (party.isLeader(id)) {
            UUID next = party.members.iterator().next();
            party.leader = next;
            Player p = Bukkit.getPlayer(next);
            if (p != null) MessageUtil.sendMessage(p, "party.leader-now");
        }
        if (notify) { /* 调用方负责提示 */ }
    }

    /** 绑定地牢世界 */
    public void bindDungeon(Party party, String world) {
        if (party != null) party.dungeonWorld = world;
    }

    /** 玩家退出游戏：从队伍移除（队长则转让） */
    public void onQuit(UUID id) {
        Party party = byPlayer.get(id);
        if (party != null) removeMember(party, id, false);
    }

    public List<UUID> members(UUID id) {
        Party p = byPlayer.get(id);
        return p == null ? List.of() : new ArrayList<>(p.members);
    }

    public void clearAll() {
        byPlayer.clear();
        byId.clear();
    }
}