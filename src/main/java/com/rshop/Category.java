package com.rshop;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A shop category backed by shops/<key>.yml. */
public final class Category {
    private static final int MAX_PAGES = 100;

    private final String key;
    private final File file;
    private YamlConfiguration cfg;
    private final List<ShopItem> items = new ArrayList<>();

    public Category(String key, File file) {
        this.key = key;
        this.file = file;
        load();
    }

    public void load() {
        cfg = YamlConfiguration.loadConfiguration(file);
        items.clear();
        ConfigurationSection sec = cfg.getConfigurationSection("items");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(k);
            if (s == null) continue;
            ShopItem si = ShopItem.from(k, s);
            if (si != null) items.add(si);
        }
    }

    public String key() { return key; }
    public YamlConfiguration config() { return cfg; }
    public List<ShopItem> items() { return Collections.unmodifiableList(items); }
    public int rows() { return Math.max(1, Math.min(6, cfg.getInt("rows", 3))); }
    public int pages() { return Math.max(1, cfg.getInt("pages", 1)); }
    public String permission() { return cfg.getString("permission", ""); }

    /** Slots that /addhanditem may fill. */
    public List<Integer> autoSlots() {
        int size = rows() * 9;
        if (cfg.contains("auto-slots")) {
            List<Integer> l = Text.slots(cfg.getString("auto-slots"), size);
            if (!l.isEmpty()) return l;
        }
        Set<Integer> reserved = new HashSet<>();
        reserved.add(cfg.getInt("back-button.slot", size - 9));
        reserved.add(cfg.getInt("icons.previous-page-slot", size - 9));
        reserved.add(cfg.getInt("icons.next-page-slot", size - 1));
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < size; i++) if (!reserved.contains(i)) out.add(i);
        return out;
    }

    /** First free {page, slot}. Creates new pages as needed. */
    public int[] nextFree() {
        Set<String> used = new HashSet<>();
        for (ShopItem it : items) used.add(it.page() + ":" + it.slot());
        List<Integer> slots = autoSlots();
        for (int page = 1; page <= MAX_PAGES; page++) {
            for (int s : slots) {
                if (!used.contains(page + ":" + s)) return new int[]{page, s};
            }
        }
        throw new IllegalStateException("shop is completely full");
    }

    /** Adds the given stack in the next free slot/page and saves. Returns {page, slot}. */
    public int[] addAuto(ItemStack hand, double price) throws IOException {
        int[] pos = nextFree();

        String base = hand.getType().name().toLowerCase().replace('_', '-');
        String k = base;
        int n = 2;
        while (cfg.contains("items." + k)) k = base + "-" + n++;

        String p = "items." + k;
        cfg.set(p + ".material", hand.getType().name());
        cfg.set(p + ".price", price);
        cfg.set(p + ".page", pos[0]);
        cfg.set(p + ".slot", pos[1]);
        cfg.set(p + ".amount", 1); // always sold 1 at a time, whatever stack was held
        if (hand.hasItemMeta()) {
            ItemStack copy = hand.clone();
            copy.setAmount(1);
            cfg.set(p + ".item", copy);
        }
        if (pos[0] > pages()) cfg.set("pages", pos[0]);

        cfg.save(file);
        load();
        return pos;
    }

    /** Removes the item at page/slot. Returns false if none. */
    public boolean remove(int page, int slot) throws IOException {
        for (ShopItem it : items) {
            if (it.page() == page && it.slot() == slot) {
                cfg.set("items." + it.key(), null);
                cfg.save(file);
                load();
                return true;
            }
        }
        return false;
    }

    /** Moves an item to page/slot; swaps with whatever is there. */
    public void move(String itemKey, int page, int slot) throws IOException {
        ShopItem a = null;
        ShopItem other = null;
        for (ShopItem it : items) {
            if (it.key().equals(itemKey)) a = it;
        }
        if (a == null) throw new IllegalStateException("item no longer exists");
        for (ShopItem it : items) {
            if (it != a && it.page() == page && it.slot() == slot) other = it;
        }
        if (other != null) {
            cfg.set("items." + other.key() + ".page", a.page());
            cfg.set("items." + other.key() + ".slot", a.slot());
        }
        cfg.set("items." + a.key() + ".page", page);
        cfg.set("items." + a.key() + ".slot", slot);
        if (page > pages()) cfg.set("pages", page);
        cfg.save(file);
        load();
    }

    public File file() { return file; }

    public static Material material(String name, Material fallback) {
        Material m = name == null ? null : Material.matchMaterial(name);
        return (m == null || !m.isItem()) ? fallback : m;
    }
}
