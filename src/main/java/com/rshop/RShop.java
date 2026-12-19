package com.rshop;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

public final class RShop extends JavaPlugin {

    private static RShop instance;

    private Economy economy;
    private YamlConfiguration lang, mainGui, buyGui, shardsBuyGui, shardsCfg;
    private final Map<String, Category> categories = new LinkedHashMap<>();
    private final List<ShardItem> shardItems = new ArrayList<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    public static RShop get() { return instance; }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        for (String res : new String[]{"lang.yml", "shards.yml", "gui/maingui.yml", "gui/buy.yml", "gui/shardsbuy.yml"}) {
            if (!new File(getDataFolder(), res).exists()) saveResource(res, false);
        }
        File shopsDir = new File(getDataFolder(), "shops");
        if (!shopsDir.exists()) {
            for (String s : new String[]{"end", "nether", "gear", "food"}) saveResource("shops/" + s + ".yml", false);
        }

        if (!setupEconomy()) {
            getLogger().severe("Vault + an economy plugin are required. Disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        loadAll();

        ShopCommand cmd = new ShopCommand(this);
        for (String name : new String[]{"shop", "addhanditem"}) {
            PluginCommand pc = getCommand(name);
            if (pc != null) {
                pc.setExecutor(cmd);
                pc.setTabCompleter(cmd);
            }
        }
        getServer().getPluginManager().registerEvents(new MenuListener(), this);
        getLogger().info("rShop enabled with " + categories.size() + " categories.");
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    /* ------------------------------------------------------------ loading */

    private YamlConfiguration yaml(String path) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), path));
    }

    public void loadAll() {
        reloadConfig();
        lang = yaml("lang.yml");
        mainGui = yaml("gui/maingui.yml");
        buyGui = yaml("gui/buy.yml");
        shardsBuyGui = yaml("gui/shardsbuy.yml");
        shardsCfg = yaml("shards.yml");

        categories.clear();
        File[] files = new File(getDataFolder(), "shops").listFiles((d, n) -> n.toLowerCase().endsWith(".yml"));
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                String key = f.getName().substring(0, f.getName().length() - 4).toLowerCase();
                categories.put(key, new Category(key, f));
            }
        }

        shardItems.clear();
        ConfigurationSection si = shardsCfg.getConfigurationSection("items");
        if (si != null) {
            for (String k : si.getKeys(false)) {
                ConfigurationSection s = si.getConfigurationSection(k);
                if (s != null) shardItems.add(new ShardItem(k, s));
            }
        }
    }

    public YamlConfiguration lang() { return lang; }
    public YamlConfiguration mainGui() { return mainGui; }
    public YamlConfiguration buyGui() { return buyGui; }
    public YamlConfiguration shardsBuyGui() { return shardsBuyGui; }
    public YamlConfiguration shardsCfg() { return shardsCfg; }
    public Map<String, Category> categories() { return categories; }
    public Category category(String key) { return key == null ? null : categories.get(key.toLowerCase()); }
    public List<ShardItem> shardItems() { return shardItems; }
    public boolean shardsEnabled() { return shardsCfg.getBoolean("shards-enabled", true); }

    /* ------------------------------------------------------------ messages */

    public void send(CommandSender to, String key, String... kv) {
        String m = lang.getString("messages." + key);
        if (m == null || m.isEmpty()) return;
        for (int i = 0; i + 1 < kv.length; i += 2) m = m.replace("{" + kv[i] + "}", kv[i + 1]);
        String prefix = lang.getBoolean("prefix-enable") ? lang.getString("prefix", "") : "";
        to.sendMessage(Text.color(prefix + m));
    }

    public void sound(Player p, String key) {
        String s = getConfig().getString("sounds." + key, "");
        if (s == null || s.isEmpty()) return;
        p.playSound(p.getLocation(), s, 1f, 1f);
    }

    private List<String> lines(String path) {
        if (lang.isList(path)) return lang.getStringList(path);
        String s = lang.getString(path, "");
        return s.isEmpty() ? Collections.emptyList() : Collections.singletonList(s);
    }

    private void notifyPurchase(Player p, String section, String item, String price) {
        String base = section + ".";
        if (lang.getBoolean(base + "chat.enabled")) {
            for (String l : lines(base + "chat.message")) p.sendMessage(Text.color(fill(l, item, price)));
        }
        if (lang.getBoolean(base + "actionbar.enabled")) {
            for (String l : lines(base + "actionbar.message")) {
                p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(Text.color(fill(l, item, price))));
                break;
            }
        }
        String title = "", sub = "";
        if (lang.getBoolean(base + "title.enabled")) for (String l : lines(base + "title.message")) { title = Text.color(fill(l, item, price)); break; }
        if (lang.getBoolean(base + "subtitle.enabled")) for (String l : lines(base + "subtitle.message")) { sub = Text.color(fill(l, item, price)); break; }
        if (!title.isEmpty() || !sub.isEmpty()) p.sendTitle(title, sub, 10, 40, 10);
    }

    private static String fill(String s, String item, String price) {
        return s.replace("{item}", item).replace("{price}", price);
    }

    /* ------------------------------------------------------------ formatting */

    public String formatPrice(double v) {
        DecimalFormat df = new DecimalFormat(getConfig().getString("economy.currency-format", "#,##0.##"),
                DecimalFormatSymbols.getInstance(Locale.US));
        if (getConfig().getBoolean("economy.abbreviations.enabled", true)) {
            List<String> f = getConfig().getStringList("economy.abbreviations.formats");
            if (f.isEmpty()) f = Arrays.asList("K", "M", "B", "T");
            double abs = Math.abs(v);
            int idx = -1;
            double scaled = abs;
            while (scaled >= 1000 && idx < f.size() - 1) {
                scaled /= 1000;
                idx++;
            }
            if (idx >= 0) return (v < 0 ? "-" : "") + df.format(scaled) + f.get(idx);
        }
        return df.format(v);
    }

    public String itemName(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        if (meta != null && meta.hasDisplayName()) return meta.getDisplayName();
        return Text.pretty(it.getType().name());
    }

    public String categoryName(String key) {
        String dn = mainGui.getString("main-menu.categories." + key + ".displayname");
        return dn == null ? Text.pretty(key) : Text.color(dn);
    }

    /** Item as shown in a category menu (price line added to lore). */
    public ItemStack display(ShopItem si) {
        ItemStack it = si.stack().clone();
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            List<String> lore = meta.hasLore() && meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            String line = Text.color(getConfig().getString("price-lore", "&a%price%").replace("%price%", formatPrice(si.price())));
            int idx = Math.max(0, Math.min(lore.size(), getConfig().getInt("lore-line", 1) - 1));
            lore.add(idx, line);
            meta.setLore(lore);
            it.setItemMeta(meta);
        }
        return it;
    }

    /* ------------------------------------------------------------ buying */

    private boolean onCooldown(Player p) {
        int cd = getConfig().getInt("cooldown", 0);
        if (cd <= 0) return false;
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(p.getUniqueId());
        if (last != null && now - last < cd * 1000L) return true;
        return false;
    }

    private static boolean canFit(Player p, ItemStack template, int total) {
        int max = template.getMaxStackSize();
        int space = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it == null || it.getType().isAir()) space += max;
            else if (it.isSimilar(template)) space += Math.max(0, max - it.getAmount());
            if (space >= total) return true;
        }
        return space >= total;
    }

    private static void give(Player p, ItemStack template, int total, boolean dropExtra) {
        int max = template.getMaxStackSize();
        int left = total;
        while (left > 0) {
            int n = Math.min(max, left);
            ItemStack s = template.clone();
            s.setAmount(n);
            for (ItemStack over : p.getInventory().addItem(s).values()) {
                if (dropExtra) p.getWorld().dropItemNaturally(p.getLocation(), over);
            }
            left -= n;
        }
    }

    public boolean purchase(Player p, ShopItem item, int qty) {
        if (onCooldown(p)) {
            send(p, "cooldown");
            sound(p, "failed-sound");
            return false;
        }
        double cost = item.price() * qty;
        int total = item.stack().getAmount() * qty;
        boolean ground = getConfig().getBoolean("full-inv-item-on-ground", false);

        if (!economy.has(p, cost)) {
            send(p, "not-enough-money");
            sound(p, "failed-sound");
            return false;
        }
        if (!ground && !canFit(p, item.stack(), total)) {
            send(p, "inventory-full");
            sound(p, "failed-sound");
            return false;
        }
        EconomyResponse r = economy.withdrawPlayer(p, cost);
        if (!r.transactionSuccess()) {
            send(p, "transaction-failed");
            sound(p, "failed-sound");
            return false;
        }
        give(p, item.stack(), total, ground);
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis());
        sound(p, "buy-sound");
        String name = itemName(item.stack()) + (total > 1 ? " x" + total : "");
        notifyPurchase(p, "purchase-success", name, formatPrice(cost));
        return true;
    }

    /**
     * Bulk buy: fills up to {@code stacks} EMPTY inventory slots (hotbar first) with one stack each.
     * Each stack holds the shown amount (clamped to the item's max stack size).
     */
    public boolean purchaseBulk(Player p, ShopItem item, int qty, int stacks) {
        if (onCooldown(p)) {
            send(p, "cooldown");
            sound(p, "failed-sound");
            return false;
        }
        ItemStack tpl = item.stack();
        int perStack = Math.max(1, Math.min(tpl.getAmount() * qty, tpl.getMaxStackSize()));
        double unitCost = item.price() * perStack / (double) tpl.getAmount();

        // empty storage slots: 0-8 hotbar, then 9-35
        List<Integer> free = new ArrayList<>();
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && free.size() < stacks; i++) {
            if (contents[i] == null || contents[i].getType().isAir()) free.add(i);
        }
        if (free.isEmpty()) {
            send(p, "inventory-full");
            sound(p, "failed-sound");
            return false;
        }

        int n = free.size();
        if (unitCost > 0) {
            int affordable = (int) Math.floor(economy.getBalance(p) / unitCost);
            n = Math.min(n, affordable);
        }
        if (n <= 0) {
            send(p, "not-enough-money");
            sound(p, "failed-sound");
            return false;
        }

        double cost = unitCost * n;
        EconomyResponse r = economy.withdrawPlayer(p, cost);
        if (!r.transactionSuccess()) {
            send(p, "transaction-failed");
            sound(p, "failed-sound");
            return false;
        }
        for (int k = 0; k < n; k++) {
            ItemStack s = tpl.clone();
            s.setAmount(perStack);
            p.getInventory().setItem(free.get(k), s);
        }
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis());
        sound(p, "buy-sound");
        notifyPurchase(p, "purchase-success", itemName(tpl) + " x" + (perStack * n), formatPrice(cost));
        return true;
    }

    public boolean purchaseShard(Player p, ShardItem item) {
        if (!ShardBridge.available()) {
            send(p, "shards-unavailable");
            sound(p, "failed-sound");
            return false;
        }
        if (onCooldown(p)) {
            send(p, "cooldown");
            sound(p, "failed-sound");
            return false;
        }
        if (ShardBridge.look(p) < item.price) {
            send(p, "not-enough-shards");
            sound(p, "failed-sound");
            return false;
        }
        if (!ShardBridge.take(p, item.price)) {
            send(p, "transaction-failed");
            sound(p, "failed-sound");
            return false;
        }
        if (!item.giveCommand.isEmpty()) {
            String cmd = item.giveCommand.replace("%player%", p.getName()).replace("%price%", String.valueOf(item.price));
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        }
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis());
        sound(p, "buy-sound");
        notifyPurchase(p, "purchase-shards", Text.color(item.displayName), String.valueOf(item.price));
        return true;
    }
}
