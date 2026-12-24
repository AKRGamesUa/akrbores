package ua.akrgames.akrbores.config;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.io.Reader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class ConfigManager {
    private static final String DEFAULT_PREFIX = "<GRADIENT:#084CFB>ʙᴏʀɪɴɢ ꜱʏꜱᴛᴇᴍ >>></GRADIENT:#0024FF>";

    private final JavaPlugin plugin;
    private final Map<String, BoreConfig> boreConfigs = new HashMap<>();
    private File messagesFile;
    private FileConfiguration messagesConfig;
    private final Map<String, Boolean> enabledMessages = new HashMap<>();
    private String currentLocale; // Store the current locale

    public String debugStatus() {
        StringBuilder report = new StringBuilder("[INFO] messages locale=" + currentLocale + "\n");
        ConfigurationSection selected = messagesConfig.getConfigurationSection("messages." + currentLocale);
        ConfigurationSection fallback = messagesConfig.getConfigurationSection("messages.ua");
        if (selected == null) report.append("[WARN] Selected message locale missing; using Ukrainian fallback\n");
        if (fallback == null) report.append("[ERROR] Ukrainian fallback messages missing\n");
        if (fallback != null) for (String key : fallback.getKeys(false)) {
            if (selected == null || !selected.isString(key)) report.append("[WARN] Missing/non-string localized message: ").append(key).append('\n');
        }
        ConfigurationSection configured = plugin.getConfig().getConfigurationSection("bores");
        if (configured != null) for (String id : configured.getKeys(false)) {
            if (!boreConfigs.containsKey(id)) report.append("[ERROR] Bore configuration rejected by loader: ").append(id).append('\n');
        }
        return report.toString();
    }

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;
        setupMessagesFile();
        reloadConfig();
    }

    private void setupMessagesFile() {
        messagesFile = new File(plugin.getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                try (InputStream in = plugin.getResource("messages.yml")) {
                    if (in != null) {
                        Files.copy(in, messagesFile.toPath());
                    } else {
                        messagesFile.createNewFile();
                    }
                }
            } catch (IOException e) {
                plugin.getLogger().severe("Failed to create messages.yml: " + e.getMessage());
            }
        }
        messagesConfig = loadMessagesConfig();
    }

    public void reloadConfig() {
        plugin.reloadConfig();
        boreConfigs.clear();
        FileConfiguration config = plugin.getConfig();
        mergeFeatureDefaults(config, "lag-protection");
        mergeFeatureDefaults(config, "progress");
        mergeFeatureDefaults(config, "debug-mode");
        if (!config.isSet("storage.save-interval-ticks")) {
            config.set("storage.save-interval-ticks", 100);
            plugin.saveConfig();
        }

        // Load messages.yml and locale
        messagesConfig = loadMessagesConfig();
        currentLocale = messagesConfig.getString("locale", "ua"); // Default to "ua" if locale is not specified
        loadEnabledMessages();

        ConfigurationSection boresSection = config.getConfigurationSection("bores");
        if (boresSection == null) {
            return;
        }

        boolean craftingDefaultsAdded = false;
        for (String boreId : boresSection.getKeys(false)) {
            ConfigurationSection bore = boresSection.getConfigurationSection(boreId);
            if (bore != null && !bore.isSet("crafting")) {
                bore.set("crafting.enabled", false);
                bore.set("crafting.shape", List.of("III", "IFI", " R "));
                bore.set("crafting.ingredients.I", "IRON_INGOT");
                bore.set("crafting.ingredients.F", "FURNACE");
                bore.set("crafting.ingredients.R", "REDSTONE");
                craftingDefaultsAdded = true;
            }
            if (bore != null && bore.isConfigurationSection("crafting") && !bore.isSet("crafting.category")) {
                bore.set("crafting.category", "AUTO");
                craftingDefaultsAdded = true;
            }
        }
        if (craftingDefaultsAdded) plugin.saveConfig();

        for (String boreId : boresSection.getKeys(false)) {
            ConfigurationSection boreSection = boresSection.getConfigurationSection(boreId);
            if (boreSection == null) {
                continue;
            }

            try {
                Material boreBlock = Material.getMaterial(boreSection.getString("bore-block", "FURNACE"));
                if (boreBlock == null) throw new IllegalArgumentException("Invalid bore-block");
                Material markupBlock = Material.getMaterial(boreSection.getString("markup-block", "COBBLESTONE"));
                if (markupBlock == null) throw new IllegalArgumentException("Invalid markup-block");
                int digSpeed = boreSection.getInt("dig-speed", 1);
                if (digSpeed <= 0) throw new IllegalArgumentException("dig-speed must be greater than 0");
                String headTexture = boreSection.getString("head-texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYmRmYzY3MTJmOTRiMjc4YmE2MjM5YWJhMDQxMjZhM2JhZjAwMTExNWYzNTE0Mjk0ZDYxNWFmNzlkNmJmNGRhMCJ9fX0=");
                String headDisplayName = colorize(boreSection.getString("head-display-name", "&bBore 1 Level"));
                List<String> headLore = boreSection.getStringList("head-lore").stream()
                        .map(this::colorize)
                        .collect(Collectors.toList());
                if (headLore.isEmpty()) headLore.add(colorize("&fCreates a 16x16 bore!"));
                boolean breakBedrock = boreSection.getBoolean("break-bedrock", false);
                boolean breakBarrier = boreSection.getBoolean("break-barrier", false);
                boolean breakCommandBlock = boreSection.getBoolean("break-command-block", false);

                String guiTitle = colorize(boreSection.getString("gui-title", "&6Bore Menu"));
                int guiSize = boreSection.getInt("gui-size", 36);
                if (guiSize % 9 != 0 || guiSize < 9 || guiSize > 54) throw new IllegalArgumentException("gui-size must be a multiple of 9 between 9 and 54");
                ConfigurationSection guiItemsSection = boreSection.getConfigurationSection("gui-items");
                Map<Integer, BoreGuiItem> guiItems = new HashMap<>();
                if (guiItemsSection != null) {
                    for (String slotStr : guiItemsSection.getKeys(false)) {
                        int slot = Integer.parseInt(slotStr);
                        if (slot < 0 || slot >= guiSize) throw new IllegalArgumentException("Slot " + slot + " is out of gui-size bounds");
                        ConfigurationSection itemSection = guiItemsSection.getConfigurationSection(slotStr);
                        if (itemSection != null) {
                            Material material = Material.getMaterial(itemSection.getString("material", "STONE"));
                            if (material == null) throw new IllegalArgumentException("Invalid material for slot " + slot);
                            String displayName = colorize(itemSection.getString("display-name", "Item"));
                            List<String> lore = itemSection.getStringList("lore").stream()
                                    .map(this::colorize)
                                    .collect(Collectors.toList());
                            String action = itemSection.getString("action", "none");
                            guiItems.put(slot, new BoreGuiItem(material, displayName, lore, action));
                        }
                    }
                }

                String drillTexture = boreSection.getString("bore-drill-texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDBjOWM3ZTRhNGEzNmYwMTlkZTA0OTFkYTljOGFjYzk3YmZmNjY5YThiYmM1ZjQxNGNhYWQzNjE1Njg2MjU2NSJ9fX0=");
                double standHeightOffset = boreSection.getDouble("stand-height-offset", -0.5);
                int digAreaX = boreSection.getInt("dig-area-x", 8);
                int digAreaY = boreSection.getInt("dig-area-y", 8);
                int digAreaZ = boreSection.getInt("dig-area-z", 8);
                int markupSizeX = boreSection.getInt("markup-size-x", 8);
                int markupSizeZ = boreSection.getInt("markup-size-z", 8);
                String centerParticle = boreSection.getString("center-particle", "FLAME");
                String standParticle = boreSection.getString("stand-particle", "SMOKE_NORMAL");
                int particleDensity = boreSection.getInt("particle-density", 10);
                float particleSpeed = (float) boreSection.getDouble("particle-speed", 0.1);
                String progressText = boreSection.getString("progress-text", "&eПрогрес: %progress-present%%");
                String blocksText = boreSection.getString("blocks-text", "&bБлоки: %blocks-destroyed%/%region-blocks%");
                double progressHologramYOffset = boreSection.getDouble("progress-hologram-y-offset", 1.5);
                double blocksHologramYOffset = boreSection.getDouble("blocks-hologram-y-offset", 1.0);
                int barrelSize = boreSection.getInt("barrel-size", 27);
                int particleCount = boreSection.getInt("particle-count", 8);
                String barrelTitle = boreSection.getString("barrel-title", "&aСховище бура");
                int maxDigY = boreSection.getInt("max-dig-y", 5);
                String breakSound = boreSection.getString("break-sound", "BLOCK_STONE_BREAK");

                if (digAreaX <= 0 || digAreaY <= 0 || digAreaZ <= 0 || markupSizeX <= 0 || markupSizeZ <= 0) {
                    throw new IllegalArgumentException("Dig and markup dimensions must be positive");
                }
                if (barrelSize < 9 || barrelSize > 54 || barrelSize % 9 != 0) {
                    throw new IllegalArgumentException("barrel-size must be a multiple of 9 between 9 and 54");
                }
                if (particleDensity < 0 || particleCount < 0 || !Float.isFinite(particleSpeed) || particleSpeed < 0
                        || !Double.isFinite(standHeightOffset) || !Double.isFinite(progressHologramYOffset)
                        || !Double.isFinite(blocksHologramYOffset)) {
                    throw new IllegalArgumentException("Invalid particle or hologram settings");
                }

                BoreConfig boreConfig = new BoreConfig(
                        boreId, boreBlock, markupBlock, digSpeed, headTexture, headDisplayName, headLore,
                        breakBedrock, breakBarrier, breakCommandBlock, guiTitle, guiSize, guiItems,
                        drillTexture, standHeightOffset, digAreaX, digAreaY, digAreaZ, markupSizeX, markupSizeZ,
                        centerParticle, standParticle, particleDensity, particleSpeed, progressText, blocksText,
                        progressHologramYOffset, blocksHologramYOffset, barrelSize, particleCount, barrelTitle, maxDigY, breakSound
                );
                boreConfigs.put(boreId, boreConfig);
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to load bore configuration for " + boreId + ": " + e.getMessage());
            }
        }
    }

    private void loadEnabledMessages() {
        enabledMessages.clear();
        ConfigurationSection enabledSection = messagesConfig.getConfigurationSection("enabled-messages");
        if (enabledSection != null) {
            for (String key : enabledSection.getKeys(false)) {
                enabledMessages.put(key, enabledSection.getBoolean(key, true));
            }
        }
    }

    private void mergeFeatureDefaults(FileConfiguration config, String section) {
        if (config.getDefaults() == null) {
            return;
        }
        ConfigurationSection defaults = config.getDefaults().getConfigurationSection(section);
        if (defaults == null) {
            return;
        }
        boolean changed = false;
        for (String key : defaults.getKeys(true)) {
            String path = section + "." + key;
            if (!defaults.isConfigurationSection(key) && !config.isSet(path)) {
                config.set(path, defaults.get(key));
                changed = true;
            }
        }
        if (changed) {
            plugin.saveConfig();
        }
    }

    private FileConfiguration loadMessagesConfig() {
        YamlConfiguration messages;
        try (Reader reader = Files.newBufferedReader(messagesFile.toPath(), StandardCharsets.UTF_8)) {
            messages = YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to read messages.yml as UTF-8: " + e.getMessage());
            return new YamlConfiguration();
        }
        try (InputStream defaultsStream = plugin.getResource("messages.yml")) {
            if (defaultsStream != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(defaultsStream, StandardCharsets.UTF_8));
                boolean changed = migratePrefix(messages);
                for (String locale : new String[]{"ua", "en", "pl"}) {
                    for (String key : new String[]{"lag-protection-activated", "lag-protection-restored",
                            "progress-enabled", "progress-disabled", "progress-no-bores", "progress-ended",
                            "progress-display", "progress-usage", "help-progress", "help-pause", "pause-usage",
                            "pause-no-bores", "pause-success", "resume-success", "pause-all-success",
                            "resume-all-success", "pause-storage-locked"}) {
                        String path = "messages." + locale + "." + key;
                        if (!messages.isSet(path) && defaults.isSet(path)) {
                            messages.set(path, defaults.getString(path));
                            changed = true;
                        }
                    }
                }
                if (changed) {
                    messages.save(messagesFile);
                }
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save message defaults: " + exception.getMessage());
        }
        return messages;
    }

    static boolean migratePrefix(FileConfiguration messages) {
        boolean changed = false;
        if (!messages.isSet("prefix")) {
            messages.set("prefix", DEFAULT_PREFIX);
            changed = true;
        }
        ConfigurationSection translations = messages.getConfigurationSection("messages");
        if (translations == null) return changed;
        String oldShortPrefix = "<GRADIENT:#084CFB>ʙᴏʀɪɴɢ ꜱʏꜱᴛᴇᴍ</GRADIENT:#0024FF>";
        for (String path : translations.getKeys(true)) {
            if (!translations.isString(path)) continue;
            String original = translations.getString(path);
            String migrated = original.replace(DEFAULT_PREFIX, "%prefix%").replace(oldShortPrefix, "%prefix%");
            if (!migrated.equals(original)) {
                translations.set(path, migrated);
                changed = true;
            }
        }
        return changed;
    }

    public String getMessage(String key, String... replacements) {
        // Check if the message is enabled
        if (!enabledMessages.getOrDefault(key, true)) {
            return "";
        }

        // Get the message from the specified locale section
        String message = messagesConfig.getString("messages." + currentLocale + "." + key);
        if (message == null) {
            // Fallback to default locale (ua) if the current locale doesn't have the message
            message = messagesConfig.getString("messages.ua." + key, "&cMessage not found: " + key);
        }

        message = message.replace("%prefix%", messagesConfig.getString("prefix", DEFAULT_PREFIX));

        // Apply replacements
        for (int i = 0; i < replacements.length - 1; i += 2) {
            message = message.replace(replacements[i], replacements[i + 1]);
        }

        return colorize(message);
    }

    public String colorize(String message) {
        return TextFormatter.colorize(message);
    }

    // ── Update-checker helpers ────────────────────────────────────────────────

    /** Returns true if update checking is enabled in config.yml. */
    public boolean isUpdateCheckerEnabled() {
        return plugin.getConfig().getBoolean("update-checker.enabled", true);
    }

    /** Returns true if online admins should be notified on join when an update is available. */
    public boolean isUpdateCheckerNotifyAdminsOnJoin() {
        return plugin.getConfig().getBoolean("update-checker.notify-admins-on-join", true);
    }

    // ─────────────────────────────────────────────────────────────────────────

    public Map<String, BoreConfig> getBoreConfigs() {
        return java.util.Collections.unmodifiableMap(boreConfigs);
    }

    public BoreConfig getBoreConfig(String boreId) {
        return boreConfigs.get(boreId);
    }

    public BoreConfig getBoreConfigByLocation(Location loc) {
        Material material = loc.getBlock().getType();
        for (BoreConfig config : boreConfigs.values()) {
            if (material == config.getBoreBlock()) {
                return config;
            }
        }
        return null;
    }
}
