package ua.akrgames.akrbores.bore;

import ua.akrgames.akrbores.config.BoreConfig;
import ua.akrgames.akrbores.lag.LagProtectionManager;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Bukkit;
import java.util.UUID;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;

public class BoreTask extends BukkitRunnable {

    private final Location boreLocation;
    private final BoreManager boreManager;
    private final int digSpeed;
    private final UUID playerId;
    private int displayedBlocks = -1;
    private final int minimumY;
    private int blocksDestroyed = 0;
    private int currentX, currentY, currentZ;
    private final BoreConfig boreConfig;
    private boolean isFinished = false;
    private boolean isPaused = false;
    private boolean manuallyPaused;

    boolean canPauseManually() {
        return !isFinished && !isCancelled();
    }

    boolean isManuallyPaused() {
        return manuallyPaused;
    }

    boolean isActivelyDigging() {
        return !manuallyPaused && !isPaused && canPauseManually();
    }

    void setManuallyPaused(boolean paused) {
        manuallyPaused = paused;
        if (!paused) ticksUntilWork = 0;
    }
    private boolean barrelFullMessageSent = false;
    private int ticksUntilWork;

    public BoreTask(Location boreLoc, BoreManager boreManager, BoreConfig boreConfig, UUID playerId) {
        this.boreLocation = boreLoc;
        this.boreManager = boreManager;
        this.digSpeed = boreConfig.getDigSpeed();
        this.playerId = playerId;
        this.boreConfig = boreConfig;
        this.minimumY = worldMinimumY(boreLoc.getWorld());
        this.currentX = boreLocation.getBlockX() - (boreConfig.getDigAreaX() / 2);
        this.currentY = boreLocation.getBlockY() - 1;
        this.currentZ = boreLocation.getBlockZ() - (boreConfig.getDigAreaZ() / 2);
    }

    private void sendMessage(String key) {
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) {
            player.sendMessage(boreManager.getConfigManager().getMessage(key));
        }
    }

    public BoreProgress getProgress() {
        return new BoreProgress(1, blocksDestroyed, getTotalBlocks());
    }

    String debugStatus() {
        return "state=" + (manuallyPaused ? "paused-manually" : isFinished ? "finished-awaiting-storage" : isPaused ? "paused-storage-full" : "digging")
                + " destroyed=" + blocksDestroyed + "/" + getTotalBlocks()
                + " position=" + currentX + "," + currentY + "," + currentZ;
    }

    private long getTotalBlocks() {
        return (long) boreConfig.getDigAreaX() * boreConfig.getDigAreaY() * boreConfig.getDigAreaZ();
    }

    static boolean isProgressMaterial(Material material) {
        return !material.isAir() && material != Material.WATER && material != Material.LAVA;
    }

    private static int worldMinimumY(org.bukkit.World world) {
        try {
            return ((Number) org.bukkit.World.class.getMethod("getMinHeight").invoke(world)).intValue();
        } catch (ReflectiveOperationException exception) {
            return 0;
        }
    }

    @Override
    public void run() {
        if (manuallyPaused) return;
        LagProtectionManager lagProtection = boreManager.getLagProtection();
        if (lagProtection.isThrottled()) {
            int normalInterval = Math.max(1, 20 / digSpeed);
            ticksUntilWork -= normalInterval;
            if (ticksUntilWork > 0) {
                return;
            }
            ticksUntilWork = lagProtection.getWorkIntervalTicks(normalInterval);
        } else {
            ticksUntilWork = 0;
        }
        if (isPaused) {
            if (!boreManager.getStorageManager().isBarrelInventoryFull(boreLocation)) {
                isPaused = false;
                barrelFullMessageSent = false;
            } else {
                if (!barrelFullMessageSent) {
                    sendMessage("barrel-full");
                    barrelFullMessageSent = true;
                }
                return;
            }
        }

        if (isFinished) {
            if (boreManager.getStorageManager().isBarrelInventoryEmpty(boreLocation)) {
                boreManager.cancelBoreWithReturn(boreLocation, Bukkit.getPlayer(playerId));
                sendMessage("barrel-empty");
                cancel();
            }
            return;
        }

        int xStart = boreLocation.getBlockX() - (boreConfig.getDigAreaX() / 2);
        int xEnd = xStart + boreConfig.getDigAreaX();
        int yStart = boreLocation.getBlockY() - boreConfig.getDigAreaY();
        int zStart = boreLocation.getBlockZ() - (boreConfig.getDigAreaZ() / 2);
        int zEnd = zStart + boreConfig.getDigAreaZ();

        if (boreManager.getStorageManager().isBarrelInventoryFull(boreLocation)) {
            isPaused = true;
            sendMessage("barrel-full");
            barrelFullMessageSent = true;
            updateHolograms();
            return;
        }

        // Processing one block per tick for smooth breaking
        if (currentY < yStart || currentY < Math.max(boreConfig.getMaxDigY(), minimumY)) {
            isFinished = true;
            sendMessage("bore-finished");
            updateHolograms();
            return;
        }

        Block block = boreLocation.getWorld().getBlockAt(currentX, currentY, currentZ);
        // Checking if a block is part of the markup
        boolean isMarkupBlock = block.getType() == boreConfig.getMarkupBlock() &&
                currentY == boreLocation.getBlockY() - 1 &&
                (currentX == xStart || currentX == xEnd - 1 || currentZ == zStart || currentZ == zEnd - 1);

        if (!isMarkupBlock && block != null && isProgressMaterial(block.getType()) &&
                (boreConfig.isBreakBedrock() || !block.getType().equals(Material.BEDROCK)) &&
                (boreConfig.isBreakBarrier() || !block.getType().equals(Material.BARRIER)) &&
                (boreConfig.isBreakCommandBlock() || !block.getType().equals(Material.COMMAND_BLOCK))) {
            ItemStack blockItem = new ItemStack(block.getType());
            if (!boreManager.getStorageManager().addItemToBarrel(boreLocation, blockItem)) {
                isPaused = true;
                sendMessage("barrel-full");
                barrelFullMessageSent = true;
                updateHolograms();
                return;
            }
            block.setType(Material.AIR);
            blocksDestroyed++;
            boreManager.updateBlocksDestroyed(boreLocation, blocksDestroyed);
            try {
                Sound sound = boreConfig.getResolvedBreakSound();
                if (sound != null)
                boreLocation.getWorld().playSound(new Location(boreLocation.getWorld(), currentX + 0.5, currentY + 0.5, currentZ + 0.5), sound, 1.0f, 1.0f);
            } catch (IllegalArgumentException e) {
                boreManager.recordEffectFailure("break sound", e);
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

        updateHolograms();
    }

    void renderParticles() {
        if (isCancelled() || manuallyPaused || isPaused || isFinished
                || currentY < boreLocation.getBlockY() - boreConfig.getDigAreaY()
                || currentY < Math.max(boreConfig.getMaxDigY(), minimumY)) return;
        spawnParticlesAtCurrentPosition();

        ArmorStand stand = boreManager.getDrillStands().get(boreLocation);
        if (stand != null) {
            boreManager.spawnStandParticles(stand, boreConfig);
        }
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
        LagProtectionManager lagProtection = boreManager.getLagProtection();
        int density = lagProtection.getParticleDensity(boreConfig.getParticleDensity());
        int count = lagProtection.getParticleCount(boreConfig.getParticleCount());
        if (lagProtection.isThrottled() && (density == 0 || count == 0)) {
            return;
        }
        try {
            Particle particle = boreConfig.getResolvedStandParticle();
            if (particle == null) return; // Використовуємо standParticle для точки ламання
            Location particleLoc = new Location(boreLocation.getWorld(), currentX + 0.5, currentY + 0.5, currentZ + 0.5);
            for (int i = 0; i < density; i++) {
                double offsetX = (Math.random() - 0.5) * 0.5;
                double offsetZ = (Math.random() - 0.5) * 0.5;
                boreLocation.getWorld().spawnParticle(
                        particle,
                        particleLoc.clone().add(offsetX, 0, offsetZ),
                        count,
                        0, 0, 0,
                        boreConfig.getParticleSpeed()
                );
            }
        } catch (IllegalArgumentException e) {
            boreManager.recordEffectFailure("dig particle", e);
        }
    }

    private void updateHolograms() {
        if (displayedBlocks == blocksDestroyed) return;
        Map<String, ArmorStand> holograms = boreManager.getProgressStands().get(boreLocation);
        if (holograms == null) {
            return;
        }

        displayedBlocks = blocksDestroyed;
        long totalBlocks = getTotalBlocks();
        double progress = getProgress().fraction() * 100;

        ArmorStand progressHologram = holograms.get("progress");
        if (progressHologram != null) {
            String rawProgressText = boreConfig.getProgressText().replace("%progress-present%", String.format(java.util.Locale.ROOT, "%.2f", progress));
            String progressText = boreManager.getConfigManager().colorize(rawProgressText);
            progressHologram.setCustomName(progressText);
            progressHologram.setCustomNameVisible(true);
        }

        ArmorStand blocksHologram = holograms.get("blocks");
        if (blocksHologram != null) {
            String rawBlocksText = boreConfig.getBlocksText()
                    .replace("%blocks-destroyed%", String.valueOf(blocksDestroyed))
                    .replace("%region-blocks%", String.valueOf(totalBlocks));
            String blocksText = boreManager.getConfigManager().colorize(rawBlocksText);
            blocksHologram.setCustomName(blocksText);
            blocksHologram.setCustomNameVisible(true);
        }
    }
}
