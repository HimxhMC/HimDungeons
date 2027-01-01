package com.him.dungeons.gui.dialog;

import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ShopDialogView {

    public final String title;
    public final String header;
    public final String hint;
    public final List<Row> rows = new ArrayList<>();
    public int page;
    public int pages = 1;
    public boolean allowToggle;
    public String toggleLabel;
    public String closeLabel;
    public String pagePrevLabel;
    public String pageNextLabel;
    public String pageInfo;

    public ShopDialogView(String title, String header, String hint) {
        this.title = title;
        this.header = header;
        this.hint = hint;
    }

    public static final class Row {
        public final int slot;
        public final ItemStack icon;
        public final String name;
        public final List<String> details;

        public Row(int slot, ItemStack icon, String name, List<String> details) {
            this.slot = slot;
            this.icon = icon;
            this.name = name;
            this.details = details;
        }
    }
}
