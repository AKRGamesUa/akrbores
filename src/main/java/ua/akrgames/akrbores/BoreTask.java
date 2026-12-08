package ua.akrgames.akrbores;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;

public class BoreTask extends BukkitRunnable {

    private final Location boreLocation;
    private final BoreManager boreManager;
    private final JavaPlugin plugin;
    private final int digSpeed;
    private final Player player;
    private int blocksDestroyed = 0;
    private int currentX, currentY, currentZ;
    private final BoreConfig boreConfig;
    private boolean isFinished = false;
    private boolean isPaused = false;
    private boolean barrelFullMessageSent = false;

    public BoreTask(Location boreLoc, BoreManager boreManager, JavaPlugin plugin, int digSpeed, Player player) {
        this.boreLocation = boreLoc;
        this.boreManager = boreManager;
        this.plugin = plugin;
        this.digSpeed = digSpeed;
        this.player = player;
        this.boreConfig = boreManager.getConfigManager().getBoreConfigByLocation(boreLocation);
        this.currentX = boreLocation.getBlockX() - (boreConfig.getDigAreaX() / 2);
        this.currentY = boreLocation.getBlock().getY() - 1;
        this.currentZ = boreLocation.getBlockZ() - (boreConfig.getDigAreaZ() / 2);
    }

    @Override
    public void run() {
        if (isPaused) {
            if (!boreManager.getStorageManager().isBarrelInventoryFull(boreLocation)) {
                isPaused = false;
                barrelFullMessageSent = false;
            } else {
                if (!barrelFullMessageSent) {
                    player.sendMessage(boreManager.getConfigManager().getMessage("barrel-full"));
                    barrelFullMessageSent = true;
                }
                return;
            }
        }

        if (isFinished) {
            if (boreManager.getStorageManager().isBarrelInventoryEmpty(boreLocation)) {
                boreManager.cancelBoreWithReturn(boreLocation, player);
                player.sendMessage(boreManager.getConfigManager().getMessage("barrel-empty"));
                cancel();
            }
            return;
        }

        if (boreConfig == null) {
            player.sendMessage(boreManager.getConfigManager().getMessage("bore-error"));
            boreManager.cancelBore(boreLocation, player);
            cancel();
            return;
        }

        int xStart = boreLocation.getBlockX() - (boreConfig.getDigAreaX() / 2);
        int xEnd = xStart + boreConfig.getDigAreaX();
        int yStart = boreLocation.getBlockY() - boreConfig.getDigAreaY();
        int zStart = boreLocation.getBlockZ() - (boreConfig.getDigAreaZ() / 2);
        int zEnd = zStart + boreConfig.getDigAreaZ();

        if (boreManager.getStorageManager().isBarrelInventoryFull(boreLocation)) {
            isPaused = true;
            player.sendMessage(boreManager.getConfigManager().getMessage("barrel-full"));
            barrelFullMessageSent = true;
            updateHolograms();
            return;
        }

        // Processing one block per tick for smooth breaking
        if (currentY < yStart || currentY < boreConfig.getMaxDigY()) {
            isFinished = true;
            player.sendMessage(boreManager.getConfigManager().getMessage("bore-finished"));
            updateHolograms();
            return;
        }

        Block block = boreLocation.getWorld().getBlockAt(currentX, currentY, currentZ);
        // Checking if a block is part of the markup
        boolean isMarkupBlock = block.getType() == boreConfig.getMarkupBlock() &&
                currentY == boreLocation.getBlockY() - 1 &&
                (currentX == xStart || currentX == xEnd - 1 || currentZ == zStart || currentZ == zEnd - 1);

        if (!isMarkupBlock && block != null && !block.getType().isAir() &&
                (boreConfig.isBreakBedrock() || !block.getType().equals(Material.BEDROCK)) &&
                (boreConfig.isBreakBarrier() || !block.getType().equals(Material.BARRIER)) &&
                (boreConfig.isBreakCommandBlock() || !block.getType().equals(Material.COMMAND_BLOCK))) {
            ItemStack blockItem = new ItemStack(block.getType());
            if (!boreManager.getStorageManager().addItemToBarrel(boreLocation, blockItem)) {
                isPaused = true;
                player.sendMessage(boreManager.getConfigManager().getMessage("barrel-full"));
                barrelFullMessageSent = true;
                updateHolograms();
                return;
            }
            block.setType(Material.AIR);
            blocksDestroyed++;
            boreManager.updateBlocksDestroyed(boreLocation, blocksDestroyed);
            try {
                Sound sound = Sound.valueOf(boreConfig.getBreakSound());
                boreLocation.getWorld().playSound(new Location(boreLocation.getWorld(), currentX + 0.5, currentY + 0.5, currentZ + 0.5), sound, 1.0f, 1.0f);
            } catch (IllegalArgumentException e) {
                // Ignore invalid sound
            }
        }

        // Оновлення координат
        currentX++;
        if (currentX >= xEnd) {
            currentX = xStart;
            currentZ++;
            if (currentZ >= zEnd) {
                currentZ = zStart;
                currentY--;
            }
        }

        // Rack position update
        updateDrillStandPosition();

        // Hologram and particle updates
        updateHolograms();
        spawnParticlesAtCurrentPosition();

        ArmorStand stand = boreManager.getDrillStands().get(boreLocation);
        if (stand != null) {
            boreManager.spawnStandParticles(stand, boreConfig);
        }
        // Particle challenge for the center of the drill
        boreManager.spawnCenterParticles(boreLocation, boreConfig);
    }

    private void updateDrillStandPosition() {
        ArmorStand stand = boreManager.getDrillStands().get(boreLocation);
        if (stand != null) {
            Location newStandLocation = new Location(
                    boreLocation.getWorld(),
                    currentX + 0.5,
                    currentY + 0.5 + boreConfig.getStandHeightOffset(),
                    currentZ + 0.5
            );
            stand.teleport(newStandLocation);
        }
    }

    private void spawnParticlesAtCurrentPosition() {
        try {
            Particle particle = Particle.valueOf(boreConfig.getStandParticle()); // Використовуємо standParticle для точки ламання
            Location particleLoc = new Location(boreLocation.getWorld(), currentX + 0.5, currentY + 0.5, currentZ + 0.5);
            for (int i = 0; i < boreConfig.getParticleDensity(); i++) {
                double offsetX = (Math.random() - 0.5) * 0.5;
                double offsetZ = (Math.random() - 0.5) * 0.5;
                boreLocation.getWorld().spawnParticle(
                        particle,
                        particleLoc.clone().add(offsetX, 0, offsetZ),
                        boreConfig.getParticleCount(),
                        0, 0, 0,
                        boreConfig.getParticleSpeed()
                );
            }
        } catch (IllegalArgumentException e) {
            // Ignore invalid particle
        }
    }

    private void updateHolograms() {
        Map<String, ArmorStand> holograms = boreManager.getProgressStands().get(boreLocation);
        if (holograms == null) {
            return;
        }

        long totalBlocks = (long) boreConfig.getDigAreaX() * boreConfig.getDigAreaY() * boreConfig.getDigAreaZ();
        double progress = ((double) blocksDestroyed / totalBlocks) * 100;

        ArmorStand progressHologram = holograms.get("progress");
        if (progressHologram != null) {
            String rawProgressText = boreConfig.getProgressText().replace("%progress-present%", String.format("%.2f", progress));
            String progressText = boreManager.getConfigManager().colorize(rawProgressText);
            progressHologram.setCustomName(progressText);
            progressHologram.setCustomNameVisible(true);
            // Fixed position above the central drill block
            progressHologram.teleport(new Location(
                    boreLocation.getWorld(),
                    boreLocation.getX() + 0.5,
                    boreLocation.getY() + boreConfig.getProgressHologramYOffset(),
                    boreLocation.getZ() + 0.5
            ));
        }

        ArmorStand blocksHologram = holograms.get("blocks");
        if (blocksHologram != null) {
            String rawBlocksText = boreConfig.getBlocksText()
                    .replace("%blocks-destroyed%", String.valueOf(blocksDestroyed))
                    .replace("%region-blocks%", String.valueOf(totalBlocks));
            String blocksText = boreManager.getConfigManager().colorize(rawBlocksText);
            blocksHologram.setCustomName(blocksText);
            blocksHologram.setCustomNameVisible(true);
            // Фіксована позиція над центральним блоком бура
            blocksHologram.teleport(new Location(
                    boreLocation.getWorld(),
                    boreLocation.getX() + 0.5,
                    boreLocation.getY() + boreConfig.getBlocksHologramYOffset(),
                    boreLocation.getZ() + 0.5
            ));
        }
    }
}