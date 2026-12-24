package ua.akrgames.akrbores.listener;

import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.BoreConfig;
import ua.akrgames.akrbores.config.BoreGuiItem;
import ua.akrgames.akrbores.config.ConfigManager;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class BoreListener implements Listener {

    private final JavaPlugin plugin;
    private final BoreManager boreManager;
    private final NamespacedKey boreHeadKey;
    private final NamespacedKey boreUniqueIdKey;
    private final Map<UUID, Long> placementCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Inventory> openBoreGuis = new ConcurrentHashMap<>();
    private final Map<UUID, Location> openBoreLocations = new ConcurrentHashMap<>();

    public String debugStatus() {
        return (openBoreGuis.keySet().equals(openBoreLocations.keySet()) ? "[INFO] " : "[WARN] ")
                + "gui-sessions=" + openBoreGuis.size() + " gui-locations=" + openBoreLocations.size()
                + " cooldowns=" + placementCooldowns.size() + "\n";
    }

    public BoreListener(JavaPlugin plugin, BoreManager boreManager) {
        this.plugin = plugin;
        this.boreManager = boreManager;
        this.boreHeadKey = new NamespacedKey(plugin, "bore_head");
        this.boreUniqueIdKey = new NamespacedKey(plugin, "bore_unique_id");
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        if (event.getAction().name().contains("RIGHT_CLICK_BLOCK") || event.getAction().name().contains("RIGHT_CLICK_AIR")) {
            Player player = event.getPlayer();
            UUID playerId = player.getUniqueId();
            long currentTime = System.currentTimeMillis();

            if (placementCooldowns.containsKey(playerId) && (currentTime - placementCooldowns.get(playerId)) < 1000) {
                return;
            }

            if (event.getAction().name().contains("RIGHT_CLICK_BLOCK")) {
                if (event.getClickedBlock() != null) {
                    Location clickedLoc = event.getClickedBlock().getLocation();
                    if (event.getClickedBlock().getType() == Material.BARREL) {
                        Location boreLocation = boreManager.getStorageManager().getBoreLocationByBarrel(clickedLoc);
                        if (boreLocation != null) {
                            event.setCancelled(true);
                            if (!boreManager.getStorageManager().isBarrelOwner(boreLocation, playerId)) {
                                player.sendMessage(boreManager.getConfigManager().getMessage("not-bore-owner"));
                                return;
                            }
                            boreManager.getStorageManager().openBarrelInventory(event.getPlayer(), boreLocation);
                            return;
                        }
                    }

                    Location loc = event.getClickedBlock().getLocation();
                    BoreConfig boreConfig = boreManager.getBoreConfigByLocation(loc);
                    if (boreConfig != null && boreManager.boreLocations.containsKey(loc)) {
                        UUID ownerId = boreManager.boreLocations.get(loc);
                        if (ownerId != null && !ownerId.equals(event.getPlayer().getUniqueId())) {
                            event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("not-bore-owner"));
                            event.setCancelled(true);
                            return;
                        }

                        event.setCancelled(true);

                        Inventory gui = createGui(boreConfig, event.getPlayer(), loc);
                        if (gui != null) {
                            // Track the open GUI by player UUID so the class-level
                            // onInventoryClick handler can identify it by object reference
                            // instead of calling e.getView().getTitle(). That call causes
                            // IncompatibleClassChangeError on 1.16.5 because InventoryView
                            // is an abstract class there but an interface in 1.21+.
                            UUID openerId = event.getPlayer().getUniqueId();
                            openBoreGuis.put(openerId, gui);
                            openBoreLocations.put(openerId, loc);
                            event.getPlayer().openInventory(gui);
                        } else {
                            event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("gui-error"));
                        }
                        return;
                    }
                }
            }

            if (event.getAction().name().contains("RIGHT_CLICK_AIR") || event.getAction().name().contains("RIGHT_CLICK_BLOCK")) {
                ItemStack item = event.getPlayer().getInventory().getItemInMainHand();
                if (item.getType() == Material.PLAYER_HEAD) {
                    ItemMeta meta = item.getItemMeta();
                    if (meta != null && meta.getDisplayName() != null) {
                        ConfigManager configManager = boreManager.getConfigManager();
                        if (configManager == null) {
                            event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("config-unavailable"));
                            return;
                        }
                        for (BoreConfig config : configManager.getBoreConfigs().values()) {
                            String itemDisplayName = stripFormatting(meta.getDisplayName());
                            String configDisplayName = stripFormatting(config.getHeadDisplayName());
                            if (itemDisplayName.equals(configDisplayName)) {
                                event.setCancelled(true);
                                ItemStack boreHead = item.clone();
                                boreHead.setAmount(1);
                                if (item.getAmount() > 1) {
                                    item.setAmount(item.getAmount() - 1);
                                } else {
                                    event.getPlayer().getInventory().setItemInMainHand(null);
                                }
                                event.getPlayer().updateInventory();
                                placementCooldowns.put(playerId, currentTime);
                                Location loc = event.getClickedBlock() != null ? event.getClickedBlock().getLocation() : event.getPlayer().getLocation().getBlock().getLocation();
                                loc.setY(loc.getBlockY() + 1);
                                boreManager.startBorePlacement(event.getPlayer(), config.getId(), boreHead);
                                return;
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Handles clicks inside bore GUIs.
     * Identifies the correct GUI by comparing the Inventory object reference stored
     * in openBoreGuis — never calls e.getView().getTitle(), which causes
     * IncompatibleClassChangeError on 1.16.5 (InventoryView is a class there,
     * but an interface on 1.21+ where the plugin is compiled).
     */
    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (boreManager.getStorageManager().isPausedStorage(event.getInventory())) {
            event.setCancelled(true);
            return;
        }
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player p = (Player) event.getWhoClicked();
        UUID playerId = p.getUniqueId();

        Inventory trackedGui = openBoreGuis.get(playerId);
        if (trackedGui == null) return;
        if (!trackedGui.equals(event.getInventory())) return;

        event.setCancelled(true);

        if (event.getRawSlot() < 0 || event.getRawSlot() >= trackedGui.getSize()) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;

        Location loc = openBoreLocations.get(playerId);
        if (loc == null) return;
        if (!boreManager.isBoreOwner(loc, playerId)) return;

        BoreConfig boreConfig = boreManager.getBoreConfigByLocation(loc);
        if (boreConfig == null) return;

        BoreGuiItem guiItem = boreConfig.getGuiItems().get(event.getRawSlot());
        if (guiItem != null) {
            switch (guiItem.getAction()) {
                case "start-dig":
                    boreManager.startBore(loc, p);
                    p.closeInventory();
                    break;
                case "pause-digging":
                    boreManager.changePause(p, boreManager.getBoreUniqueId(loc));
                    p.closeInventory();
                    break;
                case "cancel-digging":
                    if (p.getInventory().firstEmpty() == -1) {
                        p.sendMessage(boreManager.getConfigManager().getMessage("no-slot-for-cancel"));
                        p.closeInventory();
                    } else {
                        ItemMeta meta = clicked.getItemMeta();
                        if (meta != null && meta.getPersistentDataContainer().has(boreUniqueIdKey, PersistentDataType.STRING)) {
                            String uniqueId = meta.getPersistentDataContainer().get(boreUniqueIdKey, PersistentDataType.STRING);
                            Location boreLoc = boreManager.getBoreLocationByUniqueId(uniqueId);
                            if (boreLoc != null) {
                                boreManager.cancelBore(boreLoc, p);
                                p.sendMessage(boreManager.getConfigManager().getMessage("cancel-digging-success"));
                            }
                        }
                        p.closeInventory();
                    }
                    break;
                case "none":
                    break;
            }
        }
    }

    /**
     * Cleans up GUI tracking when the player closes the bore GUI inventory.
     */
    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        boreManager.getStorageManager().markDirty();
        if (!(event.getPlayer() instanceof Player)) return;
        UUID playerId = event.getPlayer().getUniqueId();
        Inventory trackedGui = openBoreGuis.get(playerId);
        if (trackedGui != null && trackedGui.equals(event.getInventory())) {
            openBoreGuis.remove(playerId);
            openBoreLocations.remove(playerId);
        }
    }

    @EventHandler
    public void onInventoryDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (boreManager.getStorageManager().isPausedStorage(event.getInventory())) {
            event.setCancelled(true);
            return;
        }
        Inventory gui = openBoreGuis.get(event.getWhoClicked().getUniqueId());
        if (gui != null && gui.equals(event.getInventory())
                && event.getRawSlots().stream().anyMatch(slot -> slot < gui.getSize())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (boreManager.getStorageManager().isPausedStorage(event.getInventory())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("pause-storage-locked"));
        }
    }

    @EventHandler
    public void onPlayerQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        placementCooldowns.remove(playerId);
        openBoreGuis.remove(playerId);
        openBoreLocations.remove(playerId);
    }

    public void cleanup() {
        for (UUID playerId : new java.util.ArrayList<>(openBoreGuis.keySet())) {
            Player player = plugin.getServer().getPlayer(playerId);
            if (player != null) player.closeInventory();
        }
        openBoreGuis.clear();
        openBoreLocations.clear();
        placementCooldowns.clear();
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (item.getType() == Material.PLAYER_HEAD) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null && meta.getDisplayName() != null) {
                ConfigManager configManager = boreManager.getConfigManager();
                if (configManager == null) {
                    event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("config-unavailable"));
                    return;
                }
                for (BoreConfig config : configManager.getBoreConfigs().values()) {
                    String itemDisplayName = stripFormatting(meta.getDisplayName());
                    String configDisplayName = stripFormatting(config.getHeadDisplayName());
                    if (itemDisplayName.equals(configDisplayName)) {
                        event.setCancelled(true);
                        event.getPlayer().sendMessage(boreManager.getConfigManager().getMessage("cannot-place-item"));
                        return;
                    }
                }
            }
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Location loc = block.getLocation();
        Player player = event.getPlayer();

        if (boreManager.boreLocations.containsKey(loc)) {
            BoreConfig boreConfig = boreManager.getBoreConfigByLocation(loc);
            if (boreConfig != null && block.getType() == boreConfig.getBoreBlock()) {
                event.setCancelled(true);
                player.sendMessage(boreManager.getConfigManager().getMessage("cannot-break-bore"));
                return;
            }
        }

        if (boreManager.isMarkupBlock(loc)) {
            event.setCancelled(true);
            player.sendMessage(boreManager.getConfigManager().getMessage("cannot-break-markup"));
            return;
        }

        if (block.getType() == Material.BARREL && boreManager.getStorageManager().getBoreLocationByBarrel(loc) != null) {
            event.setCancelled(true);
            player.sendMessage(boreManager.getConfigManager().getMessage("cannot-break-barrel"));
            return;
        }
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof ArmorStand) {
            ArmorStand stand = (ArmorStand) event.getEntity();
            for (Location loc : boreManager.getDrillStands().keySet()) {
                if (boreManager.getDrillStands().get(loc) == stand) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
        if (event.getRightClicked() instanceof ArmorStand) {
            ArmorStand stand = (ArmorStand) event.getRightClicked();
            for (Location loc : boreManager.getDrillStands().keySet()) {
                if (boreManager.getDrillStands().get(loc) == stand) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    private Inventory createGui(BoreConfig boreConfig, Player player, Location loc) {
        if (boreConfig == null || boreConfig.getGuiSize() <= 0) {
            return null;
        }
        String guiTitle = boreConfig.getGuiTitle();
        Inventory gui = org.bukkit.Bukkit.createInventory(null, boreConfig.getGuiSize(), guiTitle);
        String uniqueId = boreManager.getBoreUniqueId(loc);
        for (Map.Entry<Integer, BoreGuiItem> entry : boreConfig.getGuiItems().entrySet()) {
            int slot = entry.getKey();
            BoreGuiItem item = entry.getValue();
            if (slot >= 0 && slot < boreConfig.getGuiSize()) {
                ItemStack guiItem = new ItemStack(item.getMaterial());
                ItemMeta meta = guiItem.getItemMeta();
                if (meta != null) {
                    meta.setDisplayName(item.getDisplayName());
                    meta.setLore(item.getLore());
                    if (item.getAction().equals("cancel-digging") && uniqueId != null) {
                        PersistentDataContainer data = meta.getPersistentDataContainer();
                        data.set(boreUniqueIdKey, PersistentDataType.STRING, uniqueId);
                    }
                    guiItem.setItemMeta(meta);
                }
                gui.setItem(slot, guiItem);
            }
        }
        return gui;
    }

    private String stripFormatting(String text) {
        if (text == null) return "";
        // Remove BungeeCord color codes
        text = text.replaceAll("§[0-9a-fk-or]", "");
        // Remove <SOLID:#RRGGBB> tags and content up to the next tag or end
        text = Pattern.compile("<SOLID:#[0-9A-Fa-f]{6}>(.*?)(?=<SOLID:#[0-9A-Fa-f]{6}>|$)")
                .matcher(text)
                .replaceAll("$1");
        // Remove <GRADIENT:#RRGGBB>text</GRADIENT:#RRGGBB> tags and keep the inner text
        text = Pattern.compile("<GRADIENT:#[0-9A-Fa-f]{6}>(.*?)</GRADIENT:#[0-9A-Fa-f]{6}>")
                .matcher(text)
                .replaceAll("$1");
        // Remove standard Minecraft color codes (e.g., &a, &f)
        text = ChatColor.stripColor(text);
        return text.trim();
    }
}
