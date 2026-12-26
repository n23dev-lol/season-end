package com.n23.seasonend;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SeasonEndPlugin extends JavaPlugin {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    /** Item -> the action bar text shown to a player holding it. */
    private final Map<Material, Component> hints = new EnumMap<>(Material.class);
    private BukkitTask hintTask;
    private AdminJugg adminJugg;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(new DragonListener(this), this);
        adminJugg = new AdminJugg(this);
        getServer().getPluginManager().registerEvents(adminJugg, this);
        load();
    }

    @Override
    public void onDisable() {
        if (hintTask != null) hintTask.cancel();
    }

    /** (Re)reads the config and restarts the hint task. */
    private void load() {
        reloadConfig();
        hints.clear();
        addHint("hints.bedrock", Material.BEDROCK);
        addHint("hints.dragon-egg", Material.DRAGON_EGG);

        if (hintTask != null) hintTask.cancel();
        long interval = Math.max(2L, Math.min(40L, getConfig().getLong("hints.interval-ticks", 20L)));
        hintTask = Bukkit.getScheduler().runTaskTimer(this, this::showHints, 20L, interval);
    }

    private void addHint(String path, Material material) {
        ConfigurationSection s = getConfig().getConfigurationSection(path);
        if (s == null || !s.getBoolean("enabled", true)) return;
        String text = s.getString("message", "&f{x}, {y}, {z}")
                .replace("{x}", String.valueOf(s.getInt("x")))
                .replace("{y}", String.valueOf(s.getInt("y")))
                .replace("{z}", String.valueOf(s.getInt("z")))
                .replace("{world}", s.getString("world", "world"));
        hints.put(material, LEGACY.deserialize(text));
    }

    /** Sends each player holding a hint item the coordinates, on their own action bar only. */
    private void showHints() {
        if (hints.isEmpty()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Component c = hints.get(p.getInventory().getItemInMainHand().getType());
            if (c == null) c = hints.get(p.getInventory().getItemInOffHand().getType());
            if (c != null) p.sendActionBar(c);
        }
    }

    // ---------------- dragon reward ----------------

    /** Gives the configured reward to the dragon's killer. */
    void reward(Player killer) {
        ConfigurationSection s = getConfig().getConfigurationSection("dragon-reward");
        if (s == null || !s.getBoolean("enabled", true)) return;
        Material m = Material.matchMaterial(s.getString("item", "BEDROCK"));
        if (m == null || m.isAir() || !m.isItem()) {
            getLogger().warning("dragon-reward.item is not a valid item, using BEDROCK.");
            m = Material.BEDROCK;
        }
        int amount = Math.max(1, s.getInt("amount", 1));
        for (ItemStack rest : killer.getInventory().addItem(new ItemStack(m, amount)).values()) {
            killer.getWorld().dropItemNaturally(killer.getLocation(), rest);
        }
        String msg = s.getString("message", "");
        if (!msg.isEmpty()) killer.sendMessage(LEGACY.deserialize(fill(msg, killer.getName(), amount)));
        String all = s.getString("broadcast", "");
        if (!all.isEmpty()) Bukkit.broadcast(LEGACY.deserialize(fill(all, killer.getName(), amount)));
        getLogger().info(killer.getName() + " killed the Ender Dragon and received " + amount + "x " + m.name() + ".");
    }

    private String fill(String text, String player, int amount) {
        return text.replace("{player}", player).replace("{amount}", String.valueOf(amount));
    }

    // ---------------- command ----------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("adminjugg")) {
            if (!sender.hasPermission("seasonend.adminjugg")) {
                msg(sender, getConfig().getString("messages.no-permission", "&cYou do not have permission."));
                return true;
            }
            return adminJugg.command(sender, args);
        }
        if (!sender.hasPermission("seasonend.admin")) {
            msg(sender, getConfig().getString("messages.no-permission", "&cYou do not have permission."));
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reload")) {
            load();
            msg(sender, getConfig().getString("messages.reload", "Configuration reloaded."));
        } else if (sub.equals("give") && args.length >= 2) {
            Player t = Bukkit.getPlayerExact(args[1]);
            if (t == null) {
                msg(sender, "&cPlayer not online.");
                return true;
            }
            reward(t);
            msg(sender, "Gave the dragon reward to " + t.getName() + ".");
        } else {
            msg(sender, "&7/seasonend reload &8- &7reload the config");
            msg(sender, "&7/seasonend give <player> &8- &7give the dragon reward (test)");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (cmd.getName().equalsIgnoreCase("adminjugg")) {
            return sender.hasPermission("seasonend.adminjugg") ? adminJugg.complete(args) : out;
        }
        if (!sender.hasPermission("seasonend.admin")) return out;
        if (args.length == 1) {
            for (String s : List.of("reload", "give")) if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
            }
        }
        return out;
    }

    void msg(CommandSender s, String text) {
        s.sendMessage(LEGACY.deserialize(prefix() + text));
    }

    String prefix() {
        return getConfig().getString("messages.prefix", "&8[&5SeasonEnd&8] &7");
    }

    /** Runs a task on the next tick. */
    void later(Runnable r) {
        Bukkit.getScheduler().runTask(this, r);
    }
}
