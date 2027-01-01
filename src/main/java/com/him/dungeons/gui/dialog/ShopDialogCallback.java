package com.him.dungeons.gui.dialog;

import org.bukkit.entity.Player;

public interface ShopDialogCallback {

    void onItemClick(Player player, int slot, boolean bulk);

    void onToggle(Player player);

    void onPage(Player player, int delta);

    void onClose(Player player);
}
