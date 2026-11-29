package com.him.dungeons.util;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.gui.editor.EditorSession;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

public class SelectionToolListener implements Listener {

    private final HimDungeons plugin;

    public SelectionToolListener(HimDungeons plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() != GameMode.CREATIVE) return;
        if (!p.isOp()) return;

        ItemStack item = e.getItem();
        if (item == null || item.getType() != Material.WOODEN_PICKAXE) return;
        if (e.getClickedBlock() == null) return;

        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            SelectionManager.setPos1(p.getUniqueId(), e.getClickedBlock().getLocation());
            MessageUtil.sendMessage(p, "selection.pos1", "x", e.getClickedBlock().getX(), "y", e.getClickedBlock().getY(), "z", e.getClickedBlock().getZ());
            updateVisual(p);
            e.setCancelled(true);
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            SelectionManager.setPos2(p.getUniqueId(), e.getClickedBlock().getLocation());
            MessageUtil.sendMessage(p, "selection.pos2", "x", e.getClickedBlock().getX(), "y", e.getClickedBlock().getY(), "z", e.getClickedBlock().getZ());
            
            SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
            if (sel != null) {
                MessageUtil.sendMessage(p, "selection.region", "w", sel.width, "h", sel.height, "l", sel.length);
                updateVisual(p);
            }
            e.setCancelled(true);
        }
    }
    
    private void updateVisual(Player p) {
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel == null) return;
        
        // 检查是否在编辑装饰
        com.him.dungeons.gui.editor.EditorSession session = 
                HimDungeons.getInstance().getEditorGuiManager().getSession(p.getUniqueId());
        if (session != null && session.editingDecoration) {
            // 如果是编辑装饰，画黄框
            HimDungeons.getInstance().getDebugVisualizer().showDecorationSelection(p, sel);
        } else {
            // 正常情况，画白框
            HimDungeons.getInstance().getDebugVisualizer().showSelection(p, sel, Material.WHITE_STAINED_GLASS);
        }
    }
}