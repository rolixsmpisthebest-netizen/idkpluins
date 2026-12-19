package com.rshop;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/** One entry of the shard shop. */
public final class ShardItem {
    public final String key;
    public final String displayName;
    public final Material material;
    public final boolean glow;
    public final String giveCommand;
    public final int price;
    public final int slot;
    public final int amount;
    public final List<String> lore;

    public ShardItem(String key, ConfigurationSection s) {
        this.key = key;
        this.displayName = s.getString("displayname", key);
        this.material = Category.material(s.getString("material"), Material.STONE);
        this.glow = s.getBoolean("glow", false);
        this.giveCommand = s.getString("give-command", "");
        this.price = Math.max(0, s.getInt("price", 0));
        this.slot = s.getInt("slot", 0);
        this.amount = Math.max(1, s.getInt("amount", 1));
        this.lore = s.getStringList("lore");
    }
}
