package com.n23.seasonend;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.EnderDragonPart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Finds the player who lands the final blow on an Ender Dragon and rewards them. */
final class DragonListener implements Listener {
    private final SeasonEndPlugin plugin;
    /** dragon -> the last player who damaged it. The dragon's own killer field can expire during its long death animation. */
    private final Map<UUID, UUID> lastDamager = new HashMap<>();
    private final Set<UUID> rewarded = new HashSet<>();

    DragonListener(SeasonEndPlugin plugin) {
        this.plugin = plugin;
    }

    private EnderDragon dragonOf(Entity e) {
        if (e instanceof EnderDragon d) return d;
        if (e instanceof EnderDragonPart part && part.getParent() instanceof EnderDragon d) return d;
        return null;
    }

    private Player playerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        EnderDragon dragon = dragonOf(e.getEntity());
        if (dragon == null) return;
        Player p = playerOf(e.getDamager());
        if (p != null) lastDamager.put(dragon.getUniqueId(), p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        if (!(e.getEntity() instanceof EnderDragon dragon)) return;
        UUID id = dragon.getUniqueId();
        UUID tracked = lastDamager.remove(id);
        if (!rewarded.add(id)) return; // never reward the same dragon twice

        Player killer = tracked == null ? null : Bukkit.getPlayer(tracked);
        if (killer == null) killer = dragon.getKiller();
        if (killer == null || !killer.isOnline()) {
            plugin.getLogger().info("The Ender Dragon died but no online player landed the final blow, so no reward was given.");
            return;
        }
        plugin.reward(killer);
    }
}
