package com.him.dungeons.shop;

import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ShopEntry {

    public final String id;
    public final List<ItemStack> rewards = new ArrayList<>();
    public final List<ItemStack> costs = new ArrayList<>();
    public double buy = 100.0;
    public double sell = 50.0;
    public double expBuy = 0.0;
    public double expSell = 0.0;

    public ShopEntry(String id) {
        this.id = id;
    }

    public boolean canBuy() {
        return canBuy("vault");
    }

    public boolean canBuy(String currency) {
        if ("item".equals(currency)) return buy >= 0 && !costs.isEmpty() && !rewards.isEmpty();
        return buy >= 0 && !rewards.isEmpty();
    }

    public boolean canSell() {
        return canSell("vault");
    }

    public boolean canSell(String currency) {
        if ("item".equals(currency)) return sell >= 0 && !costs.isEmpty() && !rewards.isEmpty();
        return sell >= 0 && !rewards.isEmpty();
    }

    public ItemStack icon() {
        if (rewards.isEmpty()) return null;
        ItemStack base = rewards.get(0);
        if (base == null || base.getType().isAir()) return null;
        return base.clone();
    }

    public String displayName() {
        ItemStack it = icon();
        if (it == null) return "?";
        return itemName(it);
    }

    public static String itemName(ItemStack it) {
        if (it == null || it.getType().isAir()) return "?";
        if (it.hasItemMeta() && it.getItemMeta() != null && it.getItemMeta().hasDisplayName()) {
            return it.getItemMeta().getDisplayName();
        }
        return prettyMaterial(it.getType().name());
    }

    public static String prettyMaterial(String raw) {
        String s = raw.toLowerCase().replace('_', ' ');
        StringBuilder sb = new StringBuilder();
        boolean up = true;
        for (char c : s.toCharArray()) {
            if (up && Character.isLetter(c)) {
                sb.append(Character.toUpperCase(c));
                up = false;
            } else {
                sb.append(c);
                if (c == ' ') up = true;
            }
        }
        return sb.toString();
    }
}
