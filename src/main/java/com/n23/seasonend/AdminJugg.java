package com.n23.seasonend;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Admin Juggernauts: players picked by an admin with /adminjugg. They get permanent Strength and Resistance,
 * and everyone they kill with a direct hit is banned (the ban command is configurable, default: permanent).
 */
final class AdminJugg implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final SeasonEndPlugin plugin;
    private final File file;
    private final Map<UUID, String> juggs = new LinkedHashMap<>(); // uuid -> last known name

    AdminJugg(SeasonEndPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "juggernauts.yml");
        load();
        // re-apply the buffs every second: they are gone after death, milk or /effect clear
        Bukkit.getScheduler().runTaskTimer(plugin, this::refreshBuffs, 20L, 20L);
    }

    // ---------------- config ----------------

    private ConfigurationSection cfg() {
        return plugin.getConfig().getConfigurationSection("adminjugg");
    }

    private boolean enabled() {
        ConfigurationSection s = cfg();
        return s == null || s.getBoolean("enabled", true);
    }

    private int amp(String key, int def) {
        ConfigurationSection s = cfg();
        return Math.max(0, Math.min(255, s == null ? def : s.getInt(key, def)));
    }

    // ---------------- persistence ----------------

    private void load() {
        juggs.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("players");
        if (s == null) return;
        for (String k : s.getKeys(false)) {
            try {
                juggs.put(UUID.fromString(k), s.getString(k, "unknown"));
            } catch (IllegalArgumentException ignored) {
                // skip bad entry
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, String> e : juggs.entrySet()) y.set("players." + e.getKey(), e.getValue());
        try {
            plugin.getDataFolder().mkdirs();
            File tmp = new File(plugin.getDataFolder(), "juggernauts.yml.tmp");
            y.save(tmp);
            java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException ex) {
            plugin.getLogger().warning("Could not save juggernauts.yml: " + ex.getMessage());
        }
    }

    boolean isJugg(UUID id) {
        return juggs.containsKey(id);
    }

    // ---------------- buffs ----------------

    private void refreshBuffs() {
        if (juggs.isEmpty() || !enabled()) return;
        int str = amp("strength-amplifier", 2);
        int res = amp("resistance-amplifier", 2);
        for (UUID id : juggs.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) continue;
            ensure(p, PotionEffectType.STRENGTH, str);
            ensure(p, PotionEffectType.RESISTANCE, res);
        }
    }

    private void ensure(Player p, PotionEffectType type, int amplifier) {
        PotionEffect cur = p.getPotionEffect(type);
        if (cur != null && cur.getAmplifier() >= amplifier && cur.getDuration() == PotionEffect.INFINITE_DURATION) return;
        if (cur != null && cur.getAmplifier() > amplifier) return; // someone gave them something stronger: keep it
        p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, amplifier, false, false, true));
    }

    private void removeBuffs(Player p) {
        for (PotionEffectType t : List.of(PotionEffectType.STRENGTH, PotionEffectType.RESISTANCE)) {
            PotionEffect cur = p.getPotionEffect(t);
            if (cur != null && cur.getDuration() == PotionEffect.INFINITE_DURATION) p.removePotionEffect(t);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (juggs.containsKey(p.getUniqueId())) {
            juggs.put(p.getUniqueId(), p.getName());
            plugin.later(this::refreshBuffs);
        }
    }

    // ---------------- kills -> ban ----------------

    private Player playerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        if (!enabled() || juggs.isEmpty()) return;
        Player victim = e.getEntity();
        // only a direct kill counts: the last damage must have come from the juggernaut themselves
        EntityDamageEvent cause = victim.getLastDamageCause();
        if (!(cause instanceof EntityDamageByEntityEvent ev)) return;
        Player killer = playerOf(ev.getDamager());
        if (killer == null || killer.equals(victim) || !juggs.containsKey(killer.getUniqueId())) return;

        ConfigurationSection s = cfg();
        if (juggs.containsKey(victim.getUniqueId())) return; // juggernauts never ban each other
        String immune = s == null ? "seasonend.adminjugg.immune" : s.getString("immune-permission", "seasonend.adminjugg.immune");
        if (!immune.isEmpty() && victim.hasPermission(immune)) {
            plugin.getLogger().info("[AdminJugg] " + victim.getName() + " was killed by " + killer.getName()
                    + " but is immune to the ban.");
            return;
        }
        if (s != null && !s.getBoolean("ban-victims", true)) {
            plugin.getLogger().info("[AdminJugg] ban-victims is off: " + victim.getName() + " was killed by "
                    + killer.getName() + " and was NOT banned.");
            return;
        }

        String name = victim.getName();
        String reason = (s == null ? "Slain by the Admin Juggernaut {killer}" : s.getString("ban-reason", "Slain by the Admin Juggernaut {killer}"))
                .replace("{killer}", killer.getName()).replace("{player}", name);
        String command = (s == null ? "ban {player} {reason}" : s.getString("ban-command", "ban {player} {reason}"))
                .replace("{player}", name).replace("{reason}", reason).replace("{killer}", killer.getName());
        long delay = s == null ? 40L : Math.max(1L, s.getLong("ban-delay-ticks", 40L));
        plugin.getLogger().warning("[AdminJugg] " + name + " was killed by " + killer.getName() + ". Running: /" + command);
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command), delay);
    }

    // ---------------- command ----------------

    boolean command(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            plugin.msg(sender, "&6Admin Juggernauts (" + juggs.size() + "): &f"
                    + (juggs.isEmpty() ? "none" : String.join(", ", juggs.values())));
            return true;
        }
        if (args.length == 0) {
            plugin.msg(sender, "&7/adminjugg <player> &8- &7make a player an Admin Juggernaut (run again to remove)");
            plugin.msg(sender, "&7/adminjugg list");
            return true;
        }
        Player online = Bukkit.getPlayerExact(args[0]);
        UUID existing = null;
        for (Map.Entry<UUID, String> e : juggs.entrySet()) {
            if (e.getValue().equalsIgnoreCase(args[0])) existing = e.getKey();
        }
        if (existing != null) { // toggle off (works while the player is offline too)
            String name = juggs.remove(existing);
            save();
            Player p = Bukkit.getPlayer(existing);
            if (p != null) removeBuffs(p);
            plugin.msg(sender, "&f" + name + " &7is no longer an Admin Juggernaut.");
            return true;
        }
        if (online == null) {
            plugin.msg(sender, "&cPlayer not online.");
            return true;
        }
        juggs.put(online.getUniqueId(), online.getName());
        save();
        refreshBuffs();
        plugin.msg(sender, "&f" + online.getName() + " &7is now an &cAdmin Juggernaut&7: permanent Strength "
                + (amp("strength-amplifier", 2) + 1) + " and Resistance " + (amp("resistance-amplifier", 2) + 1)
                + ", and everyone they kill is banned.");
        online.sendMessage(LEGACY.deserialize(plugin.prefix() + "&cYou are an Admin Juggernaut. &7You have bonus Strength and Resistance."));
        ConfigurationSection s = cfg();
        String announce = s == null ? "" : s.getString("announce", "");
        if (!announce.isEmpty()) Bukkit.broadcast(LEGACY.deserialize(announce.replace("{player}", online.getName())));
        return true;
    }

    List<String> complete(String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length != 1) return out;
        String cur = args[0].toLowerCase(Locale.ROOT);
        if ("list".startsWith(cur)) out.add("list");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(p.getName());
        }
        for (String n : juggs.values()) {
            if (n.toLowerCase(Locale.ROOT).startsWith(cur) && !out.contains(n)) out.add(n);
        }
        return out;
    }
}
