package ua.akrgames.akrbores;

import org.bukkit.ChatColor;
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
        loadBarrels();
        startBarrelCleanupTask();
    }

    private void saveBarrels() {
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
                    for (int i = 0; i < inventory.getSize(); i++) {
                        ItemStack item = inventory.getItem(i);
                        barrelsConfig.set(path + ".inventory." + i, item);
                    }
                }
            }
            barrelsConfig.save(barrelsFile);
        } catch (IOException e) {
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
                    if (item != null && slotIndex < tempInventory.getSize()) {
                        tempInventory.setItem(slotIndex, item);
                    }
                }
            }

            Inventory barrelInventory = Bukkit.createInventory(null, boreConfig != null ? boreConfig.getBarrelSize() : 54, barrelTitle);
            barrelInventory.setContents(tempInventory.getContents());

            barrelInventories.put(boreLocation, barrelInventory);
            barrelLocations.put(boreLocation, barrelLocation);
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
        barrelUniqueIds.put(boreLocation, uniqueId);
        barrelOwners.put(boreLocation, owner);
        saveBarrels();
    }

    public void openBarrelInventory(Player player, Location boreLocation) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory != null) {
            player.openInventory(inventory);
            saveBarrels();
        } else {
            player.sendMessage(configManager.getMessage("barrel-error"));
        }
    }

    public boolean isBarrelOwner(Location boreLocation, UUID playerId) {
        return barrelOwners.containsKey(boreLocation) && barrelOwners.get(boreLocation).equals(playerId);
    }

    public boolean addItemToBarrel(Location boreLocation, ItemStack item) {
        Inventory inventory = barrelInventories.get(boreLocation);
        if (inventory == null) {
            return false;
        }
        Map<Integer, ItemStack> leftovers = inventory.addItem(item);
        boolean success = leftovers.isEmpty();
        if (success) {
            saveBarrels();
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
                distance = barrelLocation.distance(boreLoc);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (distance <= 8.0) {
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
            barrelLocations.remove(boreLocation);
        }
        if (uniqueId != null) {
            barrelUniqueIds.remove(boreLocation);
            barrelOwners.remove(boreLocation);
            barrelsConfig.set("barrels." + uniqueId, null);
        }
        saveBarrels();
    }

    private void startBarrelCleanupTask() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
        }
        cleanupTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (barrelLocations == null || barrelLocations.isEmpty()) {
                    return;
                }
                for (Location boreLocation : new HashMap<>(barrelLocations).keySet()) {
                    Location barrelLocation = barrelLocations.get(boreLocation);
                    if (barrelLocation == null) {
                        continue;
                    }
                    boolean isEmpty = isBarrelInventoryEmpty(boreLocation);
                    boolean noActiveBore = isNoActiveBoreNearby(barrelLocation);
                    if (isEmpty && noActiveBore) {
                        removeBarrel(boreLocation);
                    }
                }
            }
        };
        cleanupTask.runTaskTimer(plugin, 20L, 20L);
    }

    public Location getBoreLocationByBarrel(Location barrelLocation) {
        for (Map.Entry<Location, Location> entry : barrelLocations.entrySet()) {
            if (entry.getValue().equals(barrelLocation)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public void cleanup() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
        }
        saveBarrels();
    }

    public void removeBarrel() {
        // Deprecated method, kept empty
    }
}