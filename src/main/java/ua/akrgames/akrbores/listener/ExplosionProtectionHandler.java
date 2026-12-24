package ua.akrgames.akrbores.listener;

import ua.akrgames.akrbores.bore.BoreManager;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.Map;

public class ExplosionProtectionHandler implements Listener {

    private final BoreManager boreManager;

    public ExplosionProtectionHandler(BoreManager boreManager) {
        this.boreManager = boreManager;
    }

    /**
     * Protection against entity explosions (TNT, creeper, ghast fireball, etc.)
     */
    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isProtectedBlock);
    }

    /**
     * Protection from block explosions (End Crystal, bed in Nether/End, respawn anchor, etc.)
     */
    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isProtectedBlock);
    }

    /**
     * Protecting ArmorStands (drills and holograms) from explosive damage
     */
    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION &&
                event.getCause() != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
            return;
        }

        if (!(event.getEntity() instanceof ArmorStand stand)) {
            return;
        }

        // Checking if it's a drill
        if (boreManager.getDrillStands().containsValue(stand)) {
            event.setCancelled(true);
            return;
        }

        // Checking if this is one of the progress holograms
        for (Map<String, ArmorStand> holograms : boreManager.getProgressStands().values()) {
            if (holograms.containsValue(stand)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /**
     * Checks if the block is part of a protected drill structure
     */
    private boolean isProtectedBlock(Block block) {
        Location loc = block.getLocation();

        // Central drill block
        if (boreManager.boreLocations.containsKey(loc)) {
            return true;
        }

        // Markup blocks
        if (boreManager.isMarkupBlock(loc)) {
            return true;
        }

        // Storage barrel
        if (block.getType() == Material.BARREL &&
                boreManager.getStorageManager().getBoreLocationByBarrel(loc) != null) {
            return true;
        }

        return false;
    }
}
