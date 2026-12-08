package ua.akrgames.akrbores;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.regions.RegionContainer;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class BoreManager {
    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private StorageManager storageManager;
    public final Map<Location, UUID> boreLocations = new ConcurrentHashMap<>();
    private final Map<Location, BukkitRunnable> boreTasks = new ConcurrentHashMap<>();
    private final Map<Location, ArmorStand> drillStands = new ConcurrentHashMap<>();
    private final Map<Location, Map<String, ArmorStand>> progressStands = new ConcurrentHashMap<>();
    private final Map<Location, String> boreUniqueIds = new ConcurrentHashMap<>();
    private final Map<Location, Integer> blocksDestroyedMap = new ConcurrentHashMap<>();
    private final NamespacedKey boreHeadKey;
    private final Map<Location, List<Location>> loadedChunks = new ConcurrentHashMap<>();

    public BoreManager(JavaPlugin plugin, ConfigManager configManager, StorageManager storageManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.storageManager = storageManager;
        this.boreHeadKey = new NamespacedKey(plugin, "bore_head");
    }

    public void setStorageManager(StorageManager storageManager) {
        this.storageManager = storageManager;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public StorageManager getStorageManager() {
        return storageManager;
    }

    public void updateBlocksDestroyed(Location location, int blocksDestroyed) {
        blocksDestroyedMap.put(location, blocksDestroyed);
    }

    public int getBlocksDestroyed(Location location) {
        return blocksDestroyedMap.getOrDefault(location, 0);
    }

    public Map<Location, ArmorStand> getDrillStands() {
        return drillStands;
    }

    public Map<Location, Map<String, ArmorStand>> getProgressStands() {
        return progressStands;
    }

    public boolean isBoreOwner(Location loc, UUID playerId) {
        return boreLocations.containsKey(loc) && boreLocations.get(loc).equals(playerId);
    }

    public String getBoreUniqueId(Location loc) {
        return boreUniqueIds.get(loc);
    }

    public Location getBoreLocationByUniqueId(String uniqueId) {
        for (Map.Entry<Location, String> entry : boreUniqueIds.entrySet()) {
            if (entry.getValue().equals(uniqueId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public BoreConfig getBoreConfigByLocation(Location loc) {
        return configManager.getBoreConfigByLocation(loc);
    }

    public boolean isMarkupBlock(Location loc) {
        for (Location boreLoc : boreLocations.keySet()) {
            BoreConfig config = getBoreConfigByLocation(boreLoc);
            if (config == null) continue;
            int xStart = boreLoc.getBlockX() - (config.getMarkupSizeX() / 2);
            int zStart = boreLoc.getBlockZ() - (config.getMarkupSizeZ() / 2);
            int xEnd = xStart + config.getMarkupSizeX();
            int zEnd = zStart + config.getMarkupSizeZ();
            int y = boreLoc.getBlockY() - 1;
            if (loc.getBlockY() == y &&
                    loc.getBlockX() >= xStart && loc.getBlockX() < xEnd &&
                    loc.getBlockZ() >= zStart && loc.getBlockZ() < zEnd &&
                    (loc.getBlockX() == xStart || loc.getBlockX() == xEnd - 1 ||
                            loc.getBlockZ() == zStart || loc.getBlockZ() == zEnd - 1)) {
                return loc.getBlock().getType() == config.getMarkupBlock();
            }
        }
        return false;
    }

    public ItemStack createBoreHead(BoreConfig boreConfig) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta == null) {
            return null;
        }
        meta.setDisplayName(boreConfig.getHeadDisplayName());
        meta.setLore(boreConfig.getHeadLore());
        applySkullTexture(meta, boreConfig.getHeadTexture());
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(boreHeadKey, PersistentDataType.BYTE, (byte) 1);
        head.setItemMeta(meta);
        return head;
    }

    /**
     * Applies a Base64 texture value to a SkullMeta across all versions (1.16.5 – 1.21.x).
     *
     * Version strategy:
     *
     *   1.16.5 – 1.21.3  →  GameProfile reflection
     *       GameProfile.getProperties() is available, inject the raw Base64 value
     *       directly into the SkullMeta profile field (or ResolvableProfile wrapper
     *       on 1.20.5–1.21.3). Reliable and texture is applied correctly.
     *
     *   1.21.4+           →  Bukkit PlayerProfile API (setOwnerProfile)
     *       Mojang restructured authlib in 1.21.4: GameProfile.getProperties() no
     *       longer exists, making the reflection path throw NoSuchMethodError.
     *       On 1.21.4+ the PlayerProfile API correctly accepts an arbitrary skin URL
     *       decoded from the Base64 value, so we use that path exclusively here.
     *
     * Detection: we attempt the GameProfile path first (it is the broader range).
     * If getProperties() throws NoSuchMethodError we know we are on 1.21.4+ and
     * fall through to the PlayerProfile API.
     */
    private void applySkullTexture(SkullMeta meta, String textureValue) {
        // --- Attempt 1: GameProfile reflection (1.16.5 – 1.21.3) ---
        try {
            Class<?> gameProfileClass = Class.forName("com.mojang.authlib.GameProfile");
            Object profile = gameProfileClass.getConstructor(UUID.class, String.class)
                    .newInstance(UUID.randomUUID(), "");
            Object properties = gameProfileClass.getMethod("getProperties").invoke(profile);
            Class<?> propertyClass = Class.forName("com.mojang.authlib.properties.Property");
            Object textureProperty = propertyClass.getConstructor(String.class, String.class)
                    .newInstance("textures", textureValue);
            java.lang.reflect.Method putMethod = Arrays.stream(properties.getClass().getMethods())
                    .filter(method -> method.getName().equals("put") && method.getParameterCount() == 2)
                    .findFirst()
                    .orElseThrow(NoSuchMethodException::new);
            putMethod.invoke(properties, "textures", textureProperty);

            Field profileField = findProfileField(meta.getClass());
            if (profileField != null) {
                profileField.setAccessible(true);
                Class<?> fieldType = profileField.getType();
                if (fieldType.equals(gameProfileClass)) {
                    // 1.16.5 – 1.20.4: field is GameProfile directly.
                    profileField.set(meta, profile);
                } else {
                    // 1.20.5 – 1.21.3: field is ResolvableProfile wrapping GameProfile.
                    try {
                        java.lang.reflect.Constructor<?> ctor =
                                fieldType.getDeclaredConstructor(gameProfileClass);
                        ctor.setAccessible(true);
                        profileField.set(meta, ctor.newInstance(profile));
                    } catch (Exception inner) {
                        java.lang.reflect.Constructor<?>[] ctors =
                                fieldType.getDeclaredConstructors();
                        if (ctors.length > 0) {
                            ctors[0].setAccessible(true);
                            profileField.set(meta, ctors[0].newInstance(profile));
                        }
                    }
                }
            } else {
                plugin.getLogger().warning(
                        "Could not find profile field in SkullMeta — texture will not be applied.");
            }
            return; // success
        } catch (NoSuchMethodException | ClassNotFoundException ignored) {
            // Older Authlib reflection is unavailable; use Bukkit's profile API.
        } catch (Exception e) {
            plugin.getLogger().warning("Could not apply skull texture via reflection: " + e.getMessage());
            return;
        }

        // --- Attempt 2: Bukkit PlayerProfile API (1.21.4+) ---
        try {
            String skinUrl = extractSkinUrl(textureValue);
            if (skinUrl == null) {
                plugin.getLogger().warning(
                        "Could not decode skin URL from texture value — texture will not be applied.");
                return;
            }
            org.bukkit.profile.PlayerProfile profile =
                    plugin.getServer().createPlayerProfile(UUID.randomUUID(), "");
            org.bukkit.profile.PlayerTextures textures = profile.getTextures();
            textures.setSkin(new java.net.URL(skinUrl));
            profile.setTextures(textures);
            meta.setOwnerProfile(profile);
        } catch (Exception e) {
            plugin.getLogger().warning("Could not apply skull texture via PlayerProfile API: " + e.getMessage());
        }
    }

    /**
     * Decodes the Base64 texture blob and returns the full skin URL contained within.
     * The blob is a Base64-encoded JSON:
     *   {"textures":{"SKIN":{"url":"https://textures.minecraft.net/texture/<hash>"}}}
     * Returns null if the URL cannot be extracted.
     */
    private String extractSkinUrl(String base64Value) {
        try {
            String json = new String(java.util.Base64.getDecoder().decode(base64Value));
            // The URL may use either http:// or https://
            int start = json.indexOf("http://textures.minecraft.net/texture/");
            if (start == -1) start = json.indexOf("https://textures.minecraft.net/texture/");
            if (start == -1) return null;
            int end = json.indexOf("\"", start);
            if (end == -1) return null;
            String url = json.substring(start, end);
            // Normalize to https — Mojang's CDN requires it on modern versions
            return url.replace("http://", "https://");
        } catch (Exception e) {
            plugin.getLogger().warning("Could not decode skin URL from texture value: " + e.getMessage());
            return null;
        }
    }

    /**
     * Searches the class hierarchy of the given SkullMeta implementation for the
     * field that holds a GameProfile or its ResolvableProfile wrapper (1.20.5+).
     * Returns the first matching field, or null if none is found.
     */
    private Field findProfileField(Class<?> clazz) {
        // First pass: well-known field names.
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            for (String name : new String[]{"profile", "resolvableProfile"}) {
                try {
                    return c.getDeclaredField(name);
                } catch (NoSuchFieldException ignored) {}
            }
        }
        // Second pass: scan by type name to catch future renames.
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                String typeName = f.getType().getSimpleName();
                if (typeName.contains("Profile")) {
                    return f;
                }
            }
        }
        return null;
    }

    public void cleanup() {
        for (Location loc : new ArrayList<>(boreLocations.keySet())) {
            cancelBoreWithReturn(loc, null);
        }
        boreTasks.values().forEach(BukkitRunnable::cancel);
        boreTasks.clear();
        drillStands.values().forEach(ArmorStand::remove);
        drillStands.clear();
        progressStands.values().forEach(holograms -> holograms.values().forEach(ArmorStand::remove));
        progressStands.clear();
        boreUniqueIds.clear();
        blocksDestroyedMap.clear();
        for (List<Location> chunks : loadedChunks.values()) {
            for (Location chunkLoc : chunks) {
                World world = chunkLoc.getWorld();
                if (world != null) {
                    int chunkX = chunkLoc.getBlockX() >> 4;
                    int chunkZ = chunkLoc.getBlockZ() >> 4;
                    world.setChunkForceLoaded(chunkX, chunkZ, false);
                }
            }
        }
        loadedChunks.clear();
    }

    private String generateUniqueId() {
        Random random = new Random();
        int id = 10000000 + random.nextInt(90000000);
        return String.valueOf(id);
    }

    private void forceLoadChunks(Location loc, BoreConfig boreConfig) {
        World world = loc.getWorld();
        if (world == null) {
            return;
        }

        int xStart = loc.getBlockX() - (int) Math.max(boreConfig.getDigAreaX() / 2.0, boreConfig.getMarkupSizeX() / 2.0);
        int xEnd = loc.getBlockX() + (int) Math.max(boreConfig.getDigAreaX() / 2.0, boreConfig.getMarkupSizeX() / 2.0);
        int zStart = loc.getBlockZ() - (int) Math.max(boreConfig.getDigAreaZ() / 2.0, boreConfig.getMarkupSizeZ() / 2.0);
        int zEnd = loc.getBlockZ() + (int) Math.max(boreConfig.getDigAreaZ() / 2.0, boreConfig.getMarkupSizeZ() / 2.0);

        int barrelX = loc.getBlockX() + 5;
        xStart = Math.min(xStart, barrelX);
        xEnd = Math.max(xEnd, barrelX);

        List<Location> chunks = new ArrayList<>();
        for (int x = xStart >> 4; x <= (xEnd >> 4); x++) {
            for (int z = zStart >> 4; z <= (zEnd >> 4); z++) {
                world.setChunkForceLoaded(x, z, true);
                chunks.add(new Location(world, x << 4, loc.getBlockY(), z << 4));
            }
        }
        loadedChunks.put(loc, chunks);
    }

    private void unloadChunks(Location loc) {
        List<Location> chunks = loadedChunks.remove(loc);
        if (chunks != null) {
            for (Location chunkLoc : chunks) {
                World world = chunkLoc.getWorld();
                if (world != null) {
                    int chunkX = chunkLoc.getBlockX() >> 4;
                    int chunkZ = chunkLoc.getBlockZ() >> 4;
                    world.setChunkForceLoaded(chunkX, chunkZ, false);
                }
            }
        }
    }

    private boolean isAreaIntersectingOrWithinExisting(Location newLoc, BoreConfig newBoreConfig) {
        World world = newLoc.getWorld();
        if (world == null) return true;

        int newXStart = newLoc.getBlockX() - (newBoreConfig.getDigAreaX() / 2);
        int newXEnd = newXStart + newBoreConfig.getDigAreaX();
        int newYStart = newLoc.getBlockY() - newBoreConfig.getDigAreaY();
        int newYEnd = newLoc.getBlockY();
        int newZStart = newLoc.getBlockZ() - (newBoreConfig.getDigAreaZ() / 2);
        int newZEnd = newZStart + newBoreConfig.getDigAreaZ();

        for (Location existingLoc : boreLocations.keySet()) {
            if (existingLoc.equals(newLoc)) continue;

            BoreConfig existingConfig = getBoreConfigByLocation(existingLoc);
            if (existingConfig == null) {
                continue;
            }

            int existingXStart = existingLoc.getBlockX() - (existingConfig.getDigAreaX() / 2);
            int existingXEnd = existingXStart + existingConfig.getDigAreaX();
            int existingYStart = existingLoc.getBlockY() - existingConfig.getDigAreaY();
            int existingYEnd = existingLoc.getBlockY();
            int existingZStart = existingLoc.getBlockZ() - (existingConfig.getDigAreaZ() / 2);
            int existingZEnd = existingZStart + existingConfig.getDigAreaZ();

            boolean intersects = !(newXEnd <= existingXStart || newXStart >= existingXEnd ||
                    newYEnd <= existingYStart || newYStart >= existingYEnd ||
                    newZEnd <= existingZStart || newZStart >= existingZEnd);

            if (intersects) {
                return true;
            }

            boolean isWithin = newLoc.getBlockX() >= existingXStart && newLoc.getBlockX() < existingXEnd &&
                    newLoc.getBlockY() >= existingYStart && newLoc.getBlockY() <= existingYEnd &&
                    newLoc.getBlockZ() >= existingZStart && newLoc.getBlockZ() < existingZEnd;

            if (isWithin) {
                return true;
            }
        }
        return false;
    }

    private boolean checkFreeSpaceForBore(Location loc, BoreConfig boreConfig, Player player) {
        World world = loc.getWorld();
        if (world == null) {
            player.sendMessage(configManager.getMessage("bore-no-space"));
            return false;
        }

        if (isAreaIntersectingOrWithinExisting(loc, boreConfig)) {
            player.sendMessage(configManager.getMessage("bore-overlap"));
            return false;
        }

        if (!loc.getBlock().isEmpty()) {
            player.sendMessage(configManager.getMessage("bore-no-space"));
            return false;
        }

        int xStart = loc.getBlockX() - (boreConfig.getMarkupSizeX() / 2);
        int zStart = loc.getBlockZ() - (boreConfig.getMarkupSizeZ() / 2);
        int y = loc.getBlockY() - 1;
        List<Material> allowedBlocks = Arrays.asList(Material.GRASS_BLOCK, Material.DIRT, Material.STONE);

        for (int x = xStart; x < xStart + boreConfig.getMarkupSizeX(); x++) {
            for (int z = zStart; z < zStart + boreConfig.getMarkupSizeZ(); z++) {
                if (x == xStart || x == xStart + boreConfig.getMarkupSizeX() - 1 || z == zStart || z == zStart + boreConfig.getMarkupSizeZ() - 1) {
                    Block block = world.getBlockAt(x, y, z);
                    if (!block.isEmpty() && !allowedBlocks.contains(block.getType())) {
                        player.sendMessage(configManager.getMessage("bore-no-space"));
                        return false;
                    }
                }
            }
        }

        Location barrelLoc = loc.clone().add(5, 0, 0);
        if (!barrelLoc.getBlock().isEmpty()) {
            player.sendMessage(configManager.getMessage("bore-no-space"));
            return false;
        }

        return true;
    }

    private boolean isInProtectedRegion(Location loc, Player player, BoreConfig boreConfig) {
        try {
            WorldGuard worldGuard = WorldGuard.getInstance();
            if (worldGuard == null) {
                return false; // WorldGuard not installed
            }
            RegionContainer container = worldGuard.getPlatform().getRegionContainer();
            if (container == null) {
                return false;
            }
            com.sk89q.worldedit.world.World adaptedWorld = BukkitAdapter.adapt(loc.getWorld());

            // Checking the center point of the drill
            ApplicableRegionSet centerRegions = container.get(adaptedWorld).getApplicableRegions(BukkitAdapter.asBlockVector(loc));
            if (centerRegions.size() > 0) {
                return true;
            }

            // Check the markup area
            int xStart = loc.getBlockX() - (boreConfig.getMarkupSizeX() / 2);
            int xEnd = xStart + boreConfig.getMarkupSizeX();
            int zStart = loc.getBlockZ() - (boreConfig.getMarkupSizeZ() / 2);
            int zEnd = zStart + boreConfig.getMarkupSizeZ();
            int y = loc.getBlockY() - 1;

            for (int x = xStart; x < xEnd; x++) {
                for (int z = zStart; z < zEnd; z++) {
                    if (x == xStart || x == xEnd - 1 || z == zStart || z == zEnd - 1) {
                        Location markupLoc = new Location(loc.getWorld(), x, y, z);
                        ApplicableRegionSet markupRegions = container.get(adaptedWorld).getApplicableRegions(BukkitAdapter.asBlockVector(markupLoc));
                        if (markupRegions.size() > 0) {
                            return true;
                        }
                    }
                }
            }

            // Checking the barrel location
            Location barrelLoc = loc.clone().add(5, 0, 0);
            ApplicableRegionSet barrelRegions = container.get(adaptedWorld).getApplicableRegions(BukkitAdapter.asBlockVector(barrelLoc));
            if (barrelRegions.size() > 0) {
                return true;
            }

            return false; // Жодна точка не перетинається з регіоном
        } catch (NoClassDefFoundError | NullPointerException e) {
            return false; // WorldGuard introduce local variable
        }
    }

    public void startBorePlacement(Player player, String boreId, ItemStack boreHead) {
        Location loc = player.getLocation().getBlock().getLocation();
        loc.setY(loc.getBlockY() + 1);

        Location blockBelow = player.getLocation().getBlock().getLocation().add(0, -1, 0);
        if (blockBelow.getBlock().getType() == Material.AIR) {
            player.sendMessage(configManager.getMessage("bore-in-air"));
            if (boreHead != null) {
                if (!player.getInventory().addItem(boreHead).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                    player.sendMessage(configManager.getMessage("give-inventory-full"));
                }
            }
            return;
        }

        BoreConfig boreConfig = configManager.getBoreConfig(boreId);
        if (boreConfig == null) {
            player.sendMessage(configManager.getMessage("set-bore-not-found", "%bore_id%", boreId));
            if (boreHead != null) {
                if (!player.getInventory().addItem(boreHead).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                    player.sendMessage(configManager.getMessage("give-inventory-full"));
                }
            }
            return;
        }

        if (boreLocations.containsKey(loc)) {
            player.sendMessage(configManager.getMessage("bore-already-exists"));
            if (boreHead != null) {
                if (!player.getInventory().addItem(boreHead).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                    player.sendMessage(configManager.getMessage("give-inventory-full"));
                }
            }
            return;
        }

        if (isInProtectedRegion(loc, player, boreConfig)) {
            player.sendMessage(configManager.getMessage("bore-in-protected-region"));
            if (boreHead != null) {
                if (!player.getInventory().addItem(boreHead).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                    player.sendMessage(configManager.getMessage("give-inventory-full"));
                }
            }
            return;
        }

        if (!checkFreeSpaceForBore(loc, boreConfig, player)) {
            if (boreHead != null) {
                if (!player.getInventory().addItem(boreHead).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                    player.sendMessage(configManager.getMessage("give-inventory-full"));
                }
            }
            return;
        }

        String uniqueId = generateUniqueId();
        boreUniqueIds.put(loc, uniqueId);

        forceLoadChunks(loc, boreConfig);

        loc.getBlock().setType(boreConfig.getBoreBlock());
        boreLocations.put(loc, player.getUniqueId());
        player.sendMessage(configManager.getMessage("bore-placed", "%bore_id%", boreId, "%unique_id%", uniqueId));

        storageManager.createBarrel(loc, boreConfig, uniqueId, player.getUniqueId());

        Location teleportLoc = loc.clone();
        teleportLoc.setY(loc.getBlockY() + 2);
        player.teleport(teleportLoc);

        Location standLoc = loc.clone().add(0.5, boreConfig.getStandHeightOffset(), 0.5);
        ArmorStand stand = (ArmorStand) loc.getWorld().spawnEntity(standLoc, EntityType.ARMOR_STAND);
        stand.setInvisible(true);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setMarker(true);
        stand.setRemoveWhenFarAway(false);
        stand.setCanPickupItems(false);

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(boreConfig.getHeadDisplayName());
            applySkullTexture(meta, boreConfig.getDrillTexture());
            head.setItemMeta(meta);
            stand.setHelmet(head);
        }
        drillStands.put(loc, stand);

        spawnCenterParticles(loc, boreConfig);

        new BukkitRunnable() {
            @Override
            public void run() {
                createMarkup(loc, boreConfig);
            }
        }.runTaskLater(plugin, 20L);
    }

    protected void spawnCenterParticles(Location loc, BoreConfig boreConfig) {
        World world = loc.getWorld();
        if (world == null) {
            return;
        }

        try {
            Particle particle = Particle.valueOf(boreConfig.getCenterParticle());
            for (int i = 0; i < boreConfig.getParticleDensity(); i++) {
                double offsetX = (Math.random() - 0.5) * 2;
                double offsetZ = (Math.random() - 0.5) * 2;
                world.spawnParticle(particle, loc.clone().add(0.5 + offsetX, 0.5, 0.5 + offsetZ), boreConfig.getParticleCount(), 0, 0, 0, boreConfig.getParticleSpeed());
            }
        } catch (IllegalArgumentException e) {
        }
    }

    protected void spawnStandParticles(ArmorStand stand, BoreConfig boreConfig) {
        if (stand == null) {
            return;
        }

        World world = stand.getWorld();
        if (world == null) {
            return;
        }

        try {
            Particle particle = Particle.valueOf(boreConfig.getStandParticle());
            for (int i = 0; i < boreConfig.getParticleDensity(); i++) {
                double offsetX = (Math.random() - 0.5) * 0.5;
                double offsetY = (Math.random() - 0.5) * 0.5;
                double offsetZ = (Math.random() - 0.5) * 0.5;
                world.spawnParticle(particle, stand.getLocation().add(offsetX, offsetY, offsetZ), boreConfig.getParticleCount(), 0, 0, 0, boreConfig.getParticleSpeed());
            }
        } catch (IllegalArgumentException e) {
        }
    }

    private void createMarkup(Location loc, BoreConfig boreConfig) {
        World world = loc.getWorld();
        int xStart = loc.getBlockX() - (boreConfig.getMarkupSizeX() / 2);
        int zStart = loc.getBlockZ() - (boreConfig.getMarkupSizeZ() / 2);
        int y = loc.getBlockY() - 1;

        for (int x = xStart; x < xStart + boreConfig.getMarkupSizeX(); x++) {
            for (int z = zStart; z < zStart + boreConfig.getMarkupSizeZ(); z++) {
                if (x == xStart || x == xStart + boreConfig.getMarkupSizeX() - 1 || z == zStart || z == zStart + boreConfig.getMarkupSizeZ() - 1) {
                    world.getBlockAt(x, y, z).setType(boreConfig.getMarkupBlock());
                }
            }
        }
    }

    public void startBore(Location loc, Player player) {
        if (boreTasks.containsKey(loc)) {
            player.sendMessage(configManager.getMessage("bore-already-running"));
            return;
        }

        BoreConfig boreConfig = configManager.getBoreConfigByLocation(loc);
        if (boreConfig == null) {
            player.sendMessage(configManager.getMessage("bore-error"));
            return;
        }

        forceLoadChunks(loc, boreConfig);

        Map<String, ArmorStand> holograms = new HashMap<>();
        Location progressLoc = loc.clone().add(0.5, boreConfig.getProgressHologramYOffset(), 0.5);
        ArmorStand progressHologram = (ArmorStand) loc.getWorld().spawnEntity(progressLoc, EntityType.ARMOR_STAND);
        progressHologram.setInvisible(true);
        progressHologram.setGravity(false);
        progressHologram.setInvulnerable(true);
        progressHologram.setMarker(true);
        progressHologram.setRemoveWhenFarAway(false);
        progressHologram.setCanPickupItems(false);
        String initialProgressText = boreConfig.getProgressText().replace("%progress-present%", "0.00");
        progressHologram.setCustomName(initialProgressText);
        progressHologram.setCustomNameVisible(true);
        holograms.put("progress", progressHologram);

        Location blocksLoc = loc.clone().add(0.5, boreConfig.getBlocksHologramYOffset(), 0.5);
        ArmorStand blocksHologram = (ArmorStand) loc.getWorld().spawnEntity(blocksLoc, EntityType.ARMOR_STAND);
        blocksHologram.setInvisible(true);
        blocksHologram.setGravity(false);
        blocksHologram.setInvulnerable(true);
        blocksHologram.setMarker(true);
        blocksHologram.setRemoveWhenFarAway(false);
        blocksHologram.setCanPickupItems(false);
        long totalBlocks = (long) boreConfig.getDigAreaX() * boreConfig.getDigAreaY() * boreConfig.getDigAreaZ();
        String initialBlocksText = boreConfig.getBlocksText()
                .replace("%blocks-destroyed%", "0")
                .replace("%region-blocks%", String.valueOf(totalBlocks));
        blocksHologram.setCustomName(initialBlocksText);
        blocksHologram.setCustomNameVisible(true);
        holograms.put("blocks", blocksHologram);

        progressStands.put(loc, holograms);

        BukkitRunnable task = new BoreTask(loc, this, plugin, boreConfig.getDigSpeed(), player);
        boreTasks.put(loc, task);
        task.runTaskTimer(plugin, 0L, 20L / boreConfig.getDigSpeed());
        player.sendMessage(configManager.getMessage("bore-started", "%unique_id%", getBoreUniqueId(loc)));
    }

    public void cancelBore(Location loc, Player player) {
        BukkitRunnable task = boreTasks.remove(loc);
        if (task != null) {
            task.cancel();
        }

        ArmorStand stand = drillStands.remove(loc);
        if (stand != null) {
            stand.remove();
        }

        Map<String, ArmorStand> holograms = progressStands.remove(loc);
        if (holograms != null) {
            holograms.values().forEach(hologram -> {
                if (hologram != null) {
                    hologram.remove();
                }
            });
        }

        boreLocations.remove(loc);
        String uniqueId = boreUniqueIds.remove(loc);
        blocksDestroyedMap.remove(loc);
        Block block = loc.getWorld().getBlockAt(loc);
        BoreConfig boreConfig = configManager.getBoreConfigByLocation(loc);
        if (block != null && boreConfig != null) {
            block.setType(Material.AIR);

            World world = loc.getWorld();
            if (world != null) {
                int xStart = loc.getBlockX() - (boreConfig.getMarkupSizeX() / 2);
                int y = loc.getBlockY() - 1;
                int zStart = loc.getBlockZ() - (boreConfig.getMarkupSizeZ() / 2);

                for (int x = xStart; x < xStart + boreConfig.getMarkupSizeX(); x++) {
                    for (int z = zStart; z < zStart + boreConfig.getMarkupSizeZ(); z++) {
                        Block b = world.getBlockAt(x, y, z);
                        if (b != null && (b.getType() == boreConfig.getBoreBlock() || b.getType() == boreConfig.getMarkupBlock())) {
                            b.setType(Material.AIR);
                        }
                    }
                }
            }

            unloadChunks(loc);

            if (player != null) {
                ItemStack boreHead = createBoreHead(boreConfig);
                if (boreHead != null) {
                    if (!player.getInventory().addItem(boreHead).isEmpty()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                        player.sendMessage(configManager.getMessage("give-inventory-full"));
                    }
                }
                if (uniqueId != null) {
                    player.sendMessage(configManager.getMessage("cancel-success", "%unique_id%", uniqueId));
                }
            }
        }
    }

    public void cancelBoreWithReturn(Location loc, Player player) {
        BukkitRunnable task = boreTasks.remove(loc);
        if (task != null) {
            task.cancel();
        }

        ArmorStand stand = drillStands.remove(loc);
        if (stand != null) {
            stand.remove();
        }

        Map<String, ArmorStand> holograms = progressStands.remove(loc);
        if (holograms != null) {
            holograms.values().forEach(hologram -> {
                if (hologram != null) {
                    hologram.remove();
                }
            });
        }

        boreLocations.remove(loc);
        String uniqueId = boreUniqueIds.remove(loc);
        blocksDestroyedMap.remove(loc);
        Block block = loc.getWorld().getBlockAt(loc);
        BoreConfig boreConfig = configManager.getBoreConfigByLocation(loc);
        if (block != null && boreConfig != null) {
            block.setType(Material.AIR);

            World world = loc.getWorld();
            if (world != null) {
                int xStart = loc.getBlockX() - (boreConfig.getMarkupSizeX() / 2);
                int y = loc.getBlockY() - 1;
                int zStart = loc.getBlockZ() - (boreConfig.getMarkupSizeZ() / 2);

                for (int x = xStart; x < xStart + boreConfig.getMarkupSizeX(); x++) {
                    for (int z = zStart; z < zStart + boreConfig.getMarkupSizeZ(); z++) {
                        Block b = world.getBlockAt(x, y, z);
                        if (b != null && (b.getType() == boreConfig.getBoreBlock() || b.getType() == boreConfig.getMarkupBlock())) {
                            b.setType(Material.AIR);
                        }
                    }
                }
            }

            storageManager.removeBarrel(loc);

            unloadChunks(loc);

            if (player != null) {
                ItemStack boreHead = createBoreHead(boreConfig);
                if (boreHead != null) {
                    if (!player.getInventory().addItem(boreHead).isEmpty()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), boreHead);
                        player.sendMessage(configManager.getMessage("give-inventory-full"));
                    }
                }
                if (uniqueId != null) {
                    player.sendMessage(configManager.getMessage("cancel-success", "%unique_id%", uniqueId));
                }
            }
        }
    }
}
