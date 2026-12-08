package ua.akrgames.akrbores;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.io.Reader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ConfigManager {

    private final JavaPlugin plugin;
    private Map<String, BoreConfig> boreConfigs = new HashMap<>();
    private File messagesFile;
    private FileConfiguration messagesConfig;
    private Map<String, Boolean> enabledMessages = new HashMap<>();
    private String currentLocale; // Store the current locale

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

        // Load messages.yml and locale
        messagesConfig = loadMessagesConfig();
        currentLocale = messagesConfig.getString("locale", "ua"); // Default to "ua" if locale is not specified
        loadEnabledMessages();

        ConfigurationSection boresSection = config.getConfigurationSection("bores");
        if (boresSection == null) {
            return;
        }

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

    private FileConfiguration loadMessagesConfig() {
        try (Reader reader = Files.newBufferedReader(messagesFile.toPath(), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to read messages.yml as UTF-8: " + e.getMessage());
            return new YamlConfiguration();
        }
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

        message = colorize(message);

        // Apply replacements
        for (int i = 0; i < replacements.length - 1; i += 2) {
            message = message.replace(replacements[i], replacements[i + 1]);
        }

        return message;
    }

    public String colorize(String message) {
        if (message == null) return "";
        // Handle <GRADIENT> tags
        Pattern gradientPattern = Pattern.compile("<GRADIENT:#([0-9A-Fa-f]{6})>(.*?)</GRADIENT:#([0-9A-Fa-f]{6})>");
        Matcher matcher = gradientPattern.matcher(message);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String startColor = matcher.group(1);
            String text = matcher.group(2);
            String endColor = matcher.group(3);
            String gradientText = applyGradient(text, startColor, endColor);
            matcher.appendReplacement(result, gradientText);
        }
        matcher.appendTail(result);
        message = result.toString();

        // Handle <SOLID> tags
        message = message.replaceAll("<SOLID:#([0-9A-Fa-f]{6})>", "§x§$1§$2§$3§$4§$5§$6")
                .replaceAll("§([0-9A-Fa-f])([0-9A-Fa-f])([0-9A-Fa-f])([0-9A-Fa-f])([0-9A-Fa-f])([0-9A-Fa-f])", "§x§$1§$2§$3§$4§$5§$6");

        // Translate standard color codes
        return ChatColor.translateAlternateColorCodes('&', message);
    }

    private String applyGradient(String text, String startColor, String endColor) {
        if (text.isEmpty()) return text;

        int[] startRGB = hexToRGB(startColor);
        int[] endRGB = hexToRGB(endColor);
        int length = stripColorCodes(text).length();
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00A7') {
                result.append(c).append(text.charAt(++i));
                continue;
            }

            int pos = stripColorCodes(text.substring(0, i)).length();
            double ratio = length > 1 ? (double) pos / (length - 1) : 0;
            int r = (int) (startRGB[0] + (endRGB[0] - startRGB[0]) * ratio);
            int g = (int) (startRGB[1] + (endRGB[1] - startRGB[1]) * ratio);
            int b = (int) (startRGB[2] + (endRGB[2] - startRGB[2]) * ratio);
            String hex = String.format("%02X%02X%02X", r, g, b);
            result.append("§x§").append(hex.charAt(0)).append("§").append(hex.charAt(1))
                    .append("§").append(hex.charAt(2)).append("§").append(hex.charAt(3))
                    .append("§").append(hex.charAt(4)).append("§").append(hex.charAt(5))
                    .append(c);
        }

        return result.toString();
    }

    private int[] hexToRGB(String hex) {
        int r = Integer.parseInt(hex.substring(0, 2), 16);
        int g = Integer.parseInt(hex.substring(2, 4), 16);
        int b = Integer.parseInt(hex.substring(4, 6), 16);
        return new int[]{r, g, b};
    }

    private String stripColorCodes(String text) {
        String stripped = ChatColor.stripColor(text);
        stripped = stripped.replaceAll("<GRADIENT:#[0-9A-Fa-f]{6}>", "")
                .replaceAll("</GRADIENT:#[0-9A-Fa-f]{6}>", "")
                .replaceAll("<SOLID:#[0-9A-Fa-f]{6}>", "");
        return stripped;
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
        return boreConfigs;
    }

    public BoreConfig getBoreConfig(String boreId) {
        return boreConfigs.get(boreId);
    }

    public BoreConfig getBoreConfigByLocation(Location loc) {
        for (BoreConfig config : boreConfigs.values()) {
            if (loc.getBlock().getType() == config.getBoreBlock()) {
                return config;
            }
        }
        return null;
    }
}

class BoreConfig {
    private final String id;
    private final Material boreBlock;
    private final Material markupBlock;
    private final int digSpeed;
    private final String headTexture;
    private final String headDisplayName;
    private final List<String> headLore;
    private final boolean breakBedrock;
    private final boolean breakBarrier;
    private final boolean breakCommandBlock;
    private final String guiTitle;
    private final int guiSize;
    private final Map<Integer, BoreGuiItem> guiItems;
    private final String drillTexture;
    private final double standHeightOffset;
    private final int digAreaX;
    private final int digAreaY;
    private final int digAreaZ;
    private final int markupSizeX;
    private final int markupSizeZ;
    private final String centerParticle;
    private final String standParticle;
    private final int particleDensity;
    private final float particleSpeed;
    private final String progressText;
    private final String blocksText;
    private final double progressHologramYOffset;
    private final double blocksHologramYOffset;
    private final int barrelSize;
    private final int particleCount;
    private final String barrelTitle;
    private final int maxDigY;
    private final String breakSound;

    public BoreConfig(String id, Material boreBlock, Material markupBlock, int digSpeed, String headTexture, String headDisplayName, List<String> headLore, boolean breakBedrock, boolean breakBarrier, boolean breakCommandBlock, String guiTitle, int guiSize, Map<Integer, BoreGuiItem> guiItems, String drillTexture, double standHeightOffset, int digAreaX, int digAreaY, int digAreaZ, int markupSizeX, int markupSizeZ, String centerParticle, String standParticle, int particleDensity, float particleSpeed, String progressText, String blocksText, double progressHologramYOffset, double blocksHologramYOffset, int barrelSize, int particleCount, String barrelTitle, int maxDigY, String breakSound) {
        this.id = id;
        this.boreBlock = boreBlock;
        this.markupBlock = markupBlock;
        this.digSpeed = digSpeed;
        this.headTexture = headTexture;
        this.headDisplayName = headDisplayName;
        this.headLore = headLore;
        this.breakBedrock = breakBedrock;
        this.breakBarrier = breakBarrier;
        this.breakCommandBlock = breakCommandBlock;
        this.guiTitle = guiTitle;
        this.guiSize = guiSize;
        this.guiItems = guiItems;
        this.drillTexture = drillTexture;
        this.standHeightOffset = standHeightOffset;
        this.digAreaX = digAreaX;
        this.digAreaY = digAreaY;
        this.digAreaZ = digAreaZ;
        this.markupSizeX = markupSizeX;
        this.markupSizeZ = markupSizeZ;
        this.centerParticle = centerParticle;
        this.standParticle = standParticle;
        this.particleDensity = particleDensity;
        this.particleSpeed = particleSpeed;
        this.progressText = progressText;
        this.blocksText = blocksText;
        this.progressHologramYOffset = progressHologramYOffset;
        this.blocksHologramYOffset = blocksHologramYOffset;
        this.barrelSize = barrelSize;
        this.particleCount = particleCount;
        this.barrelTitle = barrelTitle;
        this.maxDigY = maxDigY;
        this.breakSound = breakSound;
    }

    public String getId() { return id; }
    public Material getBoreBlock() { return boreBlock; }
    public Material getMarkupBlock() { return markupBlock; }
    public int getDigSpeed() { return digSpeed; }
    public String getHeadTexture() { return headTexture; }
    public String getHeadDisplayName() { return headDisplayName; }
    public List<String> getHeadLore() { return headLore; }
    public boolean isBreakBedrock() { return breakBedrock; }
    public boolean isBreakBarrier() { return breakBarrier; }
    public boolean isBreakCommandBlock() { return breakCommandBlock; }
    public String getGuiTitle() { return guiTitle; }
    public int getGuiSize() { return guiSize; }
    public Map<Integer, BoreGuiItem> getGuiItems() { return guiItems; }
    public BoreGuiItem getGuiItem(Material material) {
        for (BoreGuiItem item : guiItems.values()) {
            if (item.getMaterial() == material) {
                return item;
            }
        }
        return null;
    }
    public String getDrillTexture() { return drillTexture; }
    public double getStandHeightOffset() { return standHeightOffset; }
    public int getDigAreaX() { return digAreaX; }
    public int getDigAreaY() { return digAreaY; }
    public int getDigAreaZ() { return digAreaZ; }
    public int getMarkupSizeX() { return markupSizeX; }
    public int getMarkupSizeZ() { return markupSizeZ; }
    public String getCenterParticle() { return centerParticle; }
    public String getStandParticle() { return standParticle; }
    public int getParticleDensity() { return particleDensity; }
    public float getParticleSpeed() { return particleSpeed; }
    public String getProgressText() { return progressText; }
    public String getBlocksText() { return blocksText; }
    public double getProgressHologramYOffset() { return progressHologramYOffset; }
    public double getBlocksHologramYOffset() { return blocksHologramYOffset; }
    public int getBarrelSize() { return barrelSize; }
    public int getParticleCount() { return particleCount; }
    public String getBarrelTitle() { return barrelTitle; }
    public int getMaxDigY() { return maxDigY; }
    public String getBreakSound() { return breakSound; }

    public ConfigManager getConfigManager() {
        return null;
    }
}

class BoreGuiItem {
    private final Material material;
    private final String displayName;
    private final List<String> lore;
    private final String action;

    public BoreGuiItem(Material material, String displayName, List<String> lore, String action) {
        this.material = material;
        this.displayName = displayName;
        this.lore = lore;
        this.action = action;
    }

    public Material getMaterial() { return material; }
    public String getDisplayName() { return displayName; }
    public List<String> getLore() { return lore; }
    public String getAction() { return action; }
}
