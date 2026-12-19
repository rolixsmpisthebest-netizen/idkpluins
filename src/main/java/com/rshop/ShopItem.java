package com.rshop;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

/** One purchasable entry of a category. */
public final class ShopItem {
    private final String key;
    private final ItemStack stack;
    private final double price;
    private final int page;
    private final int slot;

    public ShopItem(String key, ItemStack stack, double price, int page, int slot) {
        this.key = key;
        this.stack = stack;
        this.price = price;
        this.page = page;
        this.slot = slot;
    }

    public static ShopItem from(String key, ConfigurationSection s) {
        ItemStack st = s.getItemStack("item");
        if (st == null) {
            Material m = Material.matchMaterial(s.getString("material", ""));
            if (m == null || !m.isItem() || m.isAir()) return null;
            st = new ItemStack(m);
        }
        st = st.clone();
        int amount = Math.max(1, s.getInt("amount", 1));
        st.setAmount(Math.min(amount, st.getMaxStackSize()));
        return new ShopItem(key, st, s.getDouble("price", 0), Math.max(1, s.getInt("page", 1)), s.getInt("slot", 0));
    }

    public String key() { return key; }
    public ItemStack stack() { return stack; }
    public double price() { return price; }
    public int page() { return page; }
    public int slot() { return slot; }
}
