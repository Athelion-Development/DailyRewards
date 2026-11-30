package eu.athelion.dailyrewards.util.builder;

import org.bukkit.entity.Firework;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Reward fireworks are only decoration. They were tagged with this metadata, but
 * nothing ever read it, so the explosion hurt the claiming player and everyone
 * standing next to them.
 */
public class FireworkDamageListener implements Listener {

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework
                && event.getDamager().hasMetadata(CustomFireworkBuilder.NO_DAMAGE_METADATA)) {
            event.setCancelled(true);
        }
    }
}
