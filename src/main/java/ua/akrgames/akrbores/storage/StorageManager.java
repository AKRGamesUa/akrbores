package ua.akrgames.akrbores.storage;

import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.BoreConfig;
import ua.akrgames.akrbores.config.ConfigManager;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class StorageManager {

    private final JavaPlugin plugin;
    private final BoreManager boreManager;
    private final ConfigManager configManager; // Added ConfigManager
    private final Map<Location, Inventory> barrelInventories;
    private final Map<Location, Location> barrelLocations;
    private final Map<Location, String> barrelUniqueIds;
    private final Map<Location, UUID> barrelOwners;
    private final File barrelsFile;
    private final FileConfiguration barrelsConfig;
    private BukkitRunnable cleanupTask;
    private final StorageWriter writer;
    private boolean dirty;

    public String debugStatus() {
        return writer.debugStatus() + "[INFO] storage dirty=" + dirty
                + " inventories=" + barrelInventories.size() + " locations=" + barrelLocations.size()
                + " cleanup-timer=" + (cleanupTask != null && !cleanupTask.isCancelled()) + "\n";
    }
    private final Map<Location, Location> boresByBarrel = new HashMap<>();

    public StorageManager(JavaPlugin plugin, BoreManager boreManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.boreManager = boreManager;
        this.configManager = configManager; // Initialize ConfigManager
        this.barrelInventories = new HashMap<>();
        this.barrelLocations = new HashMap<>();
        this.barrelUniqueIds = new HashMap<>();
        this.barrelOwners = new HashMap<>();
        this.barrelsFile = new File(plugin.getDataFolder(), "barrels.yml");
        this.barrelsConfig = YamlConfiguration.loadConfiguration(barrelsFile);
        this.writer = new StorageWriter(barrelsFile.toPath(), plugin.getLogger());
        loadBarrels();
        startBarrelCleanupTask();
    }

    public void markDirty() {
        dirty = true;
    }

    public void reload() {
        startBarrelCleanupTask();
    }

    private void saveBarrels() {
        dirty |= writer.consumeFailure();
        if (!dirty || writer.isBusy()) return;
        submitSnapshot();
    }

    private void submitSnapshot() {
        try {
            barrelsConfig.set("barrels", null);
            for (Map.Entry<Location, String> entry : barrelUniqueIds.entrySet()) {
                Location boreLocation = entry.getKey();
                String uniqueId = entry.getValue();
                Location barrelLocation = barrelLocations.get(boreLocation);
                Inventory inventory = barrelInventories.get(boreLocation);
                UUID owner = barrelOwners.get(boreLocation);
                if (barrelLocation != null && inventory != null && owner != null) {
                    String path = "barrels." + uniqueId;
                    barrelsConfig.set(path + ".world", barrelLocation.getWorld().getName());
                    barrelsConfig.set(path + ".x", barrelLocation.getBlockX());
                    barrelsConfig.set(path + ".y", barrelLocation.getBlockY());
                    barrelsConfig.set(path + ".z", barrelLocation.getBlockZ());
                    barrelsConfig.set(path + ".owner", owner.toString());
                    barrelsConfig.set(path + ".size", inventory.getSize());
                    for (int i = 0; i < inventory.getSize(); i++) {
                        ItemStack item = inventory.getItem(i);
                        barrelsConfig.set(path + ".inventory." + i, item);
                    }
                }
            }
            writer.save(barrelsConfig.saveToString());
            dirty = false;
        } catch (RuntimeException e) {
            plugin.getLogger().severe("Не вдалося зберегти barrels.yml: " + e.getMessage());
        }
    }

    private void loadBarrels() {
        if (!barrelsFile.exists()) {
            try {
                barrelsFile.getParentFile().mkdirs();
                barrelsFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Не вдалося створити barrels.yml: " + e.getMessage());
            }
            return;
        }

        ConfigurationSection barrelsSection = barrelsConfig.getConfigurationSection("barrels");
        if (barrelsSection == null) {
            return;
        }

        for (String uniqueId : barrelsSection.getKeys(false)) {
            String path = "barrels." + uniqueId;
            String worldName = barrelsConfig.getString(path + ".world");
            if (worldName == null || Bukkit.getWorld(worldName) == null) {
                continue;
            }
            int x = barrelsConfig.getInt(path + ".x");
            int y = barrelsConfig.getInt(path + ".y");
            int z = barrelsConfig.getInt(path + ".z");
            Location barrelLocation = new Location(Bukkit.getWorld(worldName), x, y, z);

            if (barrelLocation.getBlock().getType() != Material.BARREL) {
                continue;
            }

            String ownerString = barrelsConfig.getString(path + ".owner");
            UUID owner = null;
            if (ownerString != null) {
                try {
                    owner = UUID.fromString(ownerString);
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("Invalid owner UUID for barrel " + uniqueId + ": " + ownerString);
                }
            }

            Location boreLocation = barrelLocation.clone().add(-5, 0, 0);
            BoreConfig boreConfig = boreManager.getConfigManager().getBoreConfigByLocation(boreLocation);
            String barrelTitle = boreConfig != null ? configManager.colorize(boreConfig.getBarrelTitle()) : configManager.colorize("&aСховище бура");

            Inventory tempInventory = Bukkit.createInventory(null, 54, barrelTitle);
            ConfigurationSection inventorySection = barrelsConfig.getConfigurationSection(path + ".inventory");
            if (inventorySection != null) {
                for (String slot : inventorySection.getKeys(false)) {
                    int slotIndex;
                    try {
                        slotIndex = Integer.parseInt(slot);
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    ItemStack item = inventorySection.getItemStack(slot);
                    if (item != null && slotIndex >= 0 && slotIndex < tempInventory.getSize()) {
                        tempInventory.setItem(slotIndex, item);
                    }
                }
            }

            int size = barrelsConfig.getInt(path + ".size", boreConfig != null ? boreConfig.getBarrelSize() : 54);
            for (int slot = 0; slot < tempInventory.getSize(); slot++) {
                if (tempInventory.getItem(slot) != null) size = Math.max(size, slot + 1);
            }
            size = Math.min(54, Math.max(9, ((size + 8) / 9) * 9));
            Inventory barrelInventory = Bukkit.createInventory(null, size, barrelTitle);
            for (int slot = 0; slot < size; slot++) {
                barrelInventory.setItem(slot, tempInventory.getItem(slot));
            }

            barrelInventories.put(boreLocation, barrelInventory);
            barrelLocations.put(boreLocation, barrelLocation);
            boresByBarrel.put(barrelLocation, boreLocation);
            barrelUniqueIds.put(boreLocation, uniqueId);
            if (owner != null) {
                barrelOwners.put(boreLocation, owner);
            }
        }
    }

    public void createBarrel(Location boreLocation, BoreConfig boreConfig, String uniqueId, UUID owner) {
        Location barrelLocation = boreLocation.clone().add(5, 0, 0);
        if (!barrelLocation.getBlock().isEmpty()) {
            return;
        }

        barrelLocation.getBlock().setType(Material.BARREL);
        String barrelTitle = configManager.colorize(boreConfig.getBarrelTitle());
        Inventory barrelInventory = Bukkit.createInventory(null, boreConfig.getBarrelSize(), barrelTitle);
        barrelInventories.put(boreLocation, barrelInventory);
        barrelLocations.put(boreLocation, barrelLocation);
        boresByBarrel.put(barrelLocation, boreLocation);
        barrelUniqueIds.put(boreLocation, uniqueId);
        barrelOwners.put(boreLocation, owner);
        markDirty();
    }

    public void openBarrelInventory(Player player, Location boreLocation) {
        if (boreManager.isManuallyPaused(boreLocation)) {
            player.sendMessage(configManager.getMessage("pause-storage-locked"));
            return;
        }
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory != null) {
            player.openInventory(inventory);
            markDirty();
        } else {
            player.sendMessage(configManager.getMessage("barrel-error"));
        }
    }

    public boolean isBarrelOwner(Location boreLocation, UUID playerId) {
        return barrelOwners.containsKey(boreLocation) && barrelOwners.get(boreLocation).equals(playerId);
    }

    public void closeBarrelViewers(Location boreLocation) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory == null) return;
        for (org.bukkit.entity.HumanEntity viewer : new java.util.ArrayList<>(inventory.getViewers())) {
            viewer.closeInventory();
            viewer.sendMessage(configManager.getMessage("pause-storage-locked"));
        }
    }

    public boolean isPausedStorage(Inventory inventory) {
        Location location = inventory.getLocation();
        Location bore = location == null ? null : boresByBarrel.get(location);
        if (bore != null && boreManager.isManuallyPaused(bore)) return true;
        for (Map.Entry<Location, Inventory> entry : barrelInventories.entrySet()) {
            if (entry.getValue() == inventory && boreManager.isManuallyPaused(entry.getKey())) return true;
        }
        return false;
    }

    public boolean addItemToBarrel(Location boreLocation, ItemStack item) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory == null) {
            return false;
        }
        Map<Integer, ItemStack> leftovers = inventory.addItem(item);
        boolean success = leftovers.isEmpty();
        if (success) {
            markDirty();
        }
        return success;
    }

    public boolean isBarrelInventoryEmpty(Location boreLocation) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory == null) {
            return true;
        }
        boolean isEmpty = true;
        for (ItemStack item : inventory.getContents()) {
            if (item != null && item.getType() != Material.AIR) {
                isEmpty = false;
                break;
            }
        }
        return isEmpty;
    }

    public boolean isBarrelInventoryFull(Location boreLocation) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory == null) {
            return false;
        }
        boolean isFull = inventory.firstEmpty() == -1;
        return isFull;
    }

    private boolean isNoActiveBoreNearby(Location barrelLocation) {
        if (boreManager == null) {
            return true;
        }
        if (boreManager.boreLocations == null || boreManager.boreLocations.isEmpty()) {
            return true;
        }
        for (Location boreLoc : boreManager.boreLocations.keySet()) {
            if (boreLoc.getWorld() != barrelLocation.getWorld()) {
                continue;
            }
            double distance;
            try {
                distance = barrelLocation.distanceSquared(boreLoc);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (distance <= 64.0) {
                return false;
            }
        }
        return true;
    }

    public void removeBarrel(Location boreLocation) {
        Location barrelLocation = barrelLocations.get(boreLocation);
        Inventory inventory = barrelInventories.get(boreLocation);
        String uniqueId = barrelUniqueIds.get(boreLocation);

        if (barrelLocation != null && barrelLocation.getBlock().getType() == Material.BARREL) {
            barrelLocation.getBlock().setType(Material.AIR);
        }

        if (inventory != null) {
            barrelInventories.remove(boreLocation);
        }
        if (barrelLocation != null) {
            boresByBarrel.remove(barrelLocation);
            barrelLocations.remove(boreLocation);
        }
        if (uniqueId != null) {
            barrelUniqueIds.remove(boreLocation);
            barrelOwners.remove(boreLocation);
            barrelsConfig.set("barrels." + uniqueId, null);
        }
        markDirty();
    }

    private void startBarrelCleanupTask() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
        }
        cleanupTask = new BukkitRunnable() {
            @Override
            public void run() {
                for (Location boreLocation : new java.util.ArrayList<>(barrelLocations.keySet())) {
                    Location barrelLocation = barrelLocations.get(boreLocation);
                    if (barrelLocation == null) {
                        continue;
                    }
                    boolean isEmpty = isBarrelInventoryEmpty(boreLocation);
                    boolean noActiveBore = isNoActiveBoreNearby(barrelLocation);
                    if (isEmpty && noActiveBore) {
                        removeBarrel(boreLocation);
                    }
                    Inventory inventory = barrelInventories.get(boreLocation);
                    if (inventory != null && !inventory.getViewers().isEmpty()) dirty = true;
                }
                saveBarrels();
            }
        };
        long interval = Math.max(20L, plugin.getConfig().getLong("storage.save-interval-ticks", 100L));
        cleanupTask.runTaskTimer(plugin, interval, interval);
    }

    public Location getBoreLocationByBarrel(Location barrelLocation) {
        return boresByBarrel.get(barrelLocation);
    }

    public void cleanup() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
        }
        for (Inventory inventory : barrelInventories.values()) {
            for (org.bukkit.entity.HumanEntity viewer : new java.util.ArrayList<>(inventory.getViewers())) {
                viewer.closeInventory();
            }
        }
        try {
            submitSnapshot();
        } finally {
            writer.close();
        }
    }

    public void removeBarrel() {
        // Deprecated method, kept empty
    }
}
