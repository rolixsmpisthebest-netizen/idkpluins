package me.herobrine;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class HerobrineEvent extends JavaPlugin implements Listener {

    private static final String TAG = "rr_herobrine";

    // event state
    private boolean active = false;
    private int found = 0;
    private int total = 2;
    private long startedAt = 0;
    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> herobrines = new HashSet<>();
    private BukkitTask tickTask;
    private BukkitTask smiteTask;

    // saved data (center + loot)
    private File dataFile;
    private YamlConfiguration data;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadData();
        getServer().getPluginManager().registerEvents(this, this);
        removeLeftovers();
        getLogger().info("HerobrineEvent enabled.");
    }

    @Override
    public void onDisable() {
        cleanup();
        removeLeftovers();
    }

    private void removeLeftovers() {
        for (World w : getServer().getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getScoreboardTags().contains(TAG)) e.remove();
            }
        }
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save data.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private Component msg(String key, String... kv) {
        String s = getConfig().getString("messages." + key, "");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            s = s.replace("{" + kv[i] + "}", kv[i + 1]);
        }
        return LegacyComponentSerializer.legacyAmpersand().deserialize(s);
    }

    private void broadcast(Component c) {
        if (c.equals(Component.empty())) return;
        Bukkit.broadcast(c);
    }

    private Location center() {
        String wn = data.getString("center.world");
        if (wn != null) {
            World w = getServer().getWorld(wn);
            if (w != null) {
                return new Location(w, data.getDouble("center.x"), data.getDouble("center.y"), data.getDouble("center.z"));
            }
        }
        return getServer().getWorlds().get(0).getSpawnLocation();
    }

    /** True if the location is inside the spawn area the event is limited to. */
    private boolean inSpawn(Location loc) {
        Location c = center();
        if (loc.getWorld() == null || !loc.getWorld().equals(c.getWorld())) return false;
        double dx = loc.getX() - c.getX();
        double dz = loc.getZ() - c.getZ();
        double r = getConfig().getDouble("spawn-radius", 100);
        return dx * dx + dz * dz <= r * r;
    }

    private boolean canParticipate(Player p) {
        if (!p.isOnline() || p.isDead()) return false;
        if (p.hasPermission("herobrine.bypass")) return false;
        GameMode gm = p.getGameMode();
        if (gm != GameMode.SURVIVAL && gm != GameMode.ADVENTURE) return false;
        return inSpawn(p.getLocation());
    }

    private boolean isHerobrine(Entity e) {
        return e != null && e.getScoreboardTags().contains(TAG);
    }

    private void applyBlind(Player p) {
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                PotionEffect.INFINITE_DURATION, 0, false, false, false));
    }

    private void ensureBlind(Player p) {
        PotionEffect e = p.getPotionEffect(PotionEffectType.BLINDNESS);
        if (e == null || e.getDuration() != PotionEffect.INFINITE_DURATION) {
            applyBlind(p);
        }
    }

    // ------------------------------------------------------------------ event flow

    private void startEvent(CommandSender starter) {
        if (active) {
            starter.sendMessage("§cThe event is already running. Use /herobrine stop first.");
            return;
        }

        Location c = center();
        World world = c.getWorld();
        if (world == null) {
            starter.sendMessage("§cSpawn world not found.");
            return;
        }

        Set<UUID> inside = new HashSet<>();
        for (Player p : world.getPlayers()) {
            if (canParticipate(p)) inside.add(p.getUniqueId());
        }
        if (inside.isEmpty()) {
            starter.sendMessage("§cNo eligible players are at spawn (staff with herobrine.bypass and creative/spectator are skipped).");
            return;
        }

        total = Math.max(1, getConfig().getInt("herobrine-count", 2));
        double radius = getConfig().getDouble("spawn-radius", 100);
        double minDist = getConfig().getDouble("herobrine.min-distance-between", 20);

        // spawn the Herobrines
        List<Location> spots = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            Location spot = randomSpot(world, c, radius, spots, minDist);
            Entity e = spot == null ? null : spawnHerobrine(spot);
            if (e == null) {
                for (UUID id : herobrines) {
                    Entity old = getServer().getEntity(id);
                    if (old != null) old.remove();
                }
                herobrines.clear();
                starter.sendMessage("§cCould not find a safe spot / spawn Herobrine #" + (i + 1)
                        + ". Make sure players are near spawn so chunks are loaded, or lower spawn-radius.");
                return;
            }
            spots.add(spot);
            herobrines.add(e.getUniqueId());
        }

        active = true;
        found = 0;
        startedAt = System.currentTimeMillis();
        participants.clear();
        participants.addAll(inside);

        for (UUID id : participants) {
            Player p = getServer().getPlayer(id);
            if (p != null) applyBlind(p);
        }

        broadcast(msg("start", "total", String.valueOf(total)));

        long delay = Math.max(1, getConfig().getInt("smite.delay-seconds", 10)) * 20L;
        smiteTask = getServer().getScheduler().runTaskLater(this, this::smite, delay);
        tickTask = getServer().getScheduler().runTaskTimer(this, this::tick, 10L, 10L);
    }

    /** The "/smite * 500": lightning effect + huge damage on every participant. Totems still save them. */
    private void smite() {
        if (!active) return;
        double dmg = getConfig().getDouble("smite.damage", 500);
        for (UUID id : new ArrayList<>(participants)) {
            Player p = getServer().getPlayer(id);
            if (p == null || !p.isOnline() || p.isDead()) continue;
            GameMode gm = p.getGameMode();
            if (gm != GameMode.SURVIVAL && gm != GameMode.ADVENTURE) continue;
            p.getWorld().strikeLightningEffect(p.getLocation());
            p.setNoDamageTicks(0);
            p.damage(dmg);
        }
        broadcast(msg("smite"));
    }

    // runs every 10 ticks
    private void tick() {
        if (!active) return;

        int limit = getConfig().getInt("time-limit-seconds", 600);
        if (limit > 0 && System.currentTimeMillis() - startedAt >= limit * 1000L) {
            broadcast(msg("timeout"));
            cleanup();
            return;
        }

        Iterator<UUID> it = participants.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Player p = getServer().getPlayer(id);
            if (p == null || p.isDead()) {
                it.remove();
                continue;
            }
            if (!inSpawn(p.getLocation())) {
                p.removePotionEffect(PotionEffectType.BLINDNESS);
                p.sendMessage(msg("left"));
                it.remove();
                continue;
            }
            ensureBlind(p); // covers milk, totems, anything that clears effects
        }

        if (participants.isEmpty()) {
            cleanup();
        }
    }

    private void handleFound(Player p, Entity herobrine) {
        if (!active || !participants.contains(p.getUniqueId())) return;
        if (!herobrines.remove(herobrine.getUniqueId())) return; // already found

        found++;
        Location loc = herobrine.getLocation();
        loc.getWorld().strikeLightningEffect(loc);
        herobrine.remove();

        broadcast(msg("found",
                "player", p.getName(),
                "found", String.valueOf(found),
                "total", String.valueOf(total)));

        if (found >= total) {
            broadcast(msg("complete"));
            cleanup();
            dropLoot();
        }
    }

    private void cleanup() {
        active = false;
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (smiteTask != null) {
            smiteTask.cancel();
            smiteTask = null;
        }
        for (UUID id : herobrines) {
            Entity e = getServer().getEntity(id);
            if (e != null) e.remove();
        }
        herobrines.clear();
        for (UUID id : participants) {
            Player p = getServer().getPlayer(id);
            if (p != null) p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
        participants.clear();
    }

    // ------------------------------------------------------------------ herobrine entity

    private Location randomSpot(World world, Location c, double radius, List<Location> taken, double minDist) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double inner = Math.min(8, radius / 4);
        for (int i = 0; i < 100; i++) {
            double angle = r.nextDouble() * Math.PI * 2;
            double dist = inner + r.nextDouble() * Math.max(1, radius * 0.9 - inner);
            int x = (int) Math.floor(c.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(c.getZ() + Math.sin(angle) * dist);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;

            int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Block ground = world.getBlockAt(x, y, z);
            if (ground.isLiquid() || !ground.getType().isSolid()) continue;
            if (!ground.getRelative(0, 1, 0).isPassable() || !ground.getRelative(0, 2, 0).isPassable()) continue;

            Location loc = new Location(world, x + 0.5, y + 1, z + 0.5, r.nextFloat() * 360f, 0f);
            if (i < 60) {
                boolean tooClose = false;
                for (Location t : taken) {
                    if (t.distanceSquared(loc) < minDist * minDist) tooClose = true;
                }
                if (tooClose) continue;
            }
            return loc;
        }
        return null;
    }

    private Entity spawnHerobrine(Location loc) {
        EntityType type;
        try {
            type = EntityType.valueOf(getConfig().getString("herobrine.entity-type", "ZOMBIE").toUpperCase());
        } catch (IllegalArgumentException ex) {
            type = EntityType.ZOMBIE;
        }

        Entity e;
        try {
            e = loc.getWorld().spawnEntity(loc, type);
        } catch (IllegalArgumentException ex) {
            getLogger().warning("Cannot spawn entity type " + type + ", check herobrine.entity-type");
            return null;
        }

        e.setPersistent(false);
        e.setInvulnerable(true);
        e.setSilent(true);
        e.addScoreboardTag(TAG);
        e.customName(Component.text("Herobrine"));
        e.setCustomNameVisible(true);

        if (e instanceof LivingEntity le) {
            le.setAI(false);
            le.setRemoveWhenFarAway(false);
            le.setCanPickupItems(false);

            String owner = getConfig().getString("herobrine.head-owner", "");
            EntityEquipment eq = le.getEquipment();
            if (eq != null && owner != null && !owner.isEmpty()) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                meta.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
                head.setItemMeta(meta);
                eq.setHelmet(head);
                eq.setHelmetDropChance(0f);
            }
        }
        if (e instanceof Zombie z) {
            z.setBaby(false);
            z.setShouldBurnInDay(false);
        }
        return e;
    }

    // ------------------------------------------------------------------ loot

    private List<ItemStack> loadLoot() {
        List<ItemStack> out = new ArrayList<>();
        List<?> raw = data.getList("loot", new ArrayList<>());
        for (Object o : raw) {
            if (o instanceof ItemStack is) out.add(is);
        }
        return out;
    }

    private void saveLoot(List<ItemStack> list) {
        data.set("loot", list);
        saveData();
    }

    private void dropLoot() {
        List<ItemStack> items = loadLoot();
        if (items.isEmpty()) {
            // fallback so the event never ends with nothing
            items.add(new ItemStack(Material.DIAMOND, 16));
            items.add(new ItemStack(Material.GOLDEN_APPLE, 8));
            items.add(new ItemStack(Material.TOTEM_OF_UNDYING, 2));
        }

        final Location c = center();
        final World w = c.getWorld();
        if (w == null) return;
        final int height = getConfig().getInt("loot.height", 40);
        final double radius = getConfig().getDouble("loot.radius", 12);
        final int interval = Math.max(1, getConfig().getInt("loot.interval-ticks", 4));

        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                if (i >= items.size()) {
                    cancel();
                    return;
                }
                ThreadLocalRandom r = ThreadLocalRandom.current();
                double x = c.getX() + (r.nextDouble() * 2 - 1) * radius;
                double z = c.getZ() + (r.nextDouble() * 2 - 1) * radius;
                int ground = w.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z));
                double y = Math.min(ground + height, w.getMaxHeight() - 2);

                Item item = w.dropItem(new Location(w, x, y, z), items.get(i).clone());
                item.setVelocity(new Vector(0, 0, 0));
                item.setGlowing(true);
                i++;
            }
        }.runTaskTimer(this, 20L, interval);
    }

    // ------------------------------------------------------------------ listeners

    // Right-click on Herobrine
    @EventHandler(ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Entity target = event.getRightClicked();
        if (!isHerobrine(target)) return;
        event.setCancelled(true);
        handleFound(event.getPlayer(), target);
    }

    // Left-click / hit on Herobrine (fires even though he is invulnerable)
    @EventHandler(ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Entity target = event.getAttacked();
        if (!isHerobrine(target)) return;
        event.setCancelled(true);
        handleFound(event.getPlayer(), target);
    }

    // Arrows / tridents etc.
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!isHerobrine(event.getEntity())) return;
        event.setCancelled(true);
        Player shooter = null;
        if (event.getDamager() instanceof Player p) {
            shooter = p;
        } else if (event.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p) {
            shooter = p;
        }
        if (shooter != null) handleFound(shooter, event.getEntity());
    }

    // Totem pop clears ALL effects, so give blindness back right after
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent event) {
        if (!active || !(event.getEntity() instanceof Player p)) return;
        if (!participants.contains(p.getUniqueId())) return;
        getServer().getScheduler().runTask(this, () -> {
            if (active && participants.contains(p.getUniqueId()) && p.isOnline() && !p.isDead()) {
                applyBlind(p);
            }
        });
    }

    // Dying (no totem) = eliminated from the event
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        participants.remove(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        participants.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("herobrine.admin")) {
            sender.sendMessage("§cYou don't have permission to do that.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage("§e/herobrine <start|stop|status|setcenter|addloot|removeloot|listloot|clearloot|reload>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "start" -> startEvent(sender);

            case "stop" -> {
                if (!active) {
                    sender.sendMessage("§eNo event is running.");
                } else {
                    broadcast(msg("stopped"));
                    cleanup();
                }
            }

            case "status" -> {
                if (!active) {
                    sender.sendMessage("§eNo event is running.");
                } else {
                    sender.sendMessage("§aEvent running: §f" + found + "/" + total + " found, "
                            + participants.size() + " players still in.");
                }
            }

            case "setcenter" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("§cPlayers only.");
                    return true;
                }
                Location l = p.getLocation();
                data.set("center.world", l.getWorld().getName());
                data.set("center.x", l.getX());
                data.set("center.y", l.getY());
                data.set("center.z", l.getZ());
                saveData();
                p.sendMessage("§aEvent center set to your position. Radius: "
                        + getConfig().getDouble("spawn-radius", 100) + " blocks.");
            }

            case "addloot" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("§cPlayers only.");
                    return true;
                }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) {
                    p.sendMessage("§cHold the item (e.g. a key) in your main hand first.");
                    return true;
                }
                List<ItemStack> list = loadLoot();
                list.add(hand.clone());
                saveLoot(list);
                p.sendMessage("§aAdded " + hand.getType() + " x" + hand.getAmount()
                        + " to the loot list (#" + list.size() + ").");
            }

            case "removeloot" -> {
                List<ItemStack> list = loadLoot();
                int idx;
                try {
                    idx = Integer.parseInt(args[1]);
                } catch (Exception ex) {
                    sender.sendMessage("§eUsage: /herobrine removeloot <number from listloot>");
                    return true;
                }
                if (idx < 1 || idx > list.size()) {
                    sender.sendMessage("§cNo loot with that number.");
                    return true;
                }
                list.remove(idx - 1);
                saveLoot(list);
                sender.sendMessage("§aRemoved loot #" + idx + ".");
            }

            case "listloot" -> {
                List<ItemStack> list = loadLoot();
                if (list.isEmpty()) {
                    sender.sendMessage("§eLoot list is empty (the default diamonds/apples/totems are used).");
                } else {
                    for (int i = 0; i < list.size(); i++) {
                        ItemStack is = list.get(i);
                        sender.sendMessage("§7#" + (i + 1) + " §f" + is.getType() + " x" + is.getAmount()
                                + (is.hasItemMeta() && is.getItemMeta().hasDisplayName() ? " §8(named)" : ""));
                    }
                }
            }

            case "clearloot" -> {
                saveLoot(new ArrayList<>());
                sender.sendMessage("§aLoot list cleared.");
            }

            case "reload" -> {
                reloadConfig();
                loadData();
                sender.sendMessage("§aReloaded.");
            }

            default -> sender.sendMessage("§e/herobrine <start|stop|status|setcenter|addloot|removeloot|listloot|clearloot|reload>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("start", "stop", "status", "setcenter", "addloot", "removeloot", "listloot", "clearloot", "reload")
                    .stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        return Collections.emptyList();
    }
}
