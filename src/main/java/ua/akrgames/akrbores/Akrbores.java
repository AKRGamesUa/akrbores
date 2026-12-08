package ua.akrgames.akrbores;

import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.entity.Player;
import org.bstats.bukkit.Metrics;
import java.util.ArrayList;

public class Akrbores extends JavaPlugin {

    private ConfigManager configManager;
    private BoreManager boreManager;
    private StorageManager storageManager;
    private PluginUpdater pluginUpdater;

    @Override
    public void onEnable() {
        try {
            // Save default config.yml if it doesn't exist
            saveDefaultConfig();

            // Initialize bStats Metrics
            int pluginId = 26733;
            Metrics metrics = new Metrics(this, pluginId);

            // Initialize ConfigManager
            configManager = new ConfigManager(this);
            configManager.reloadConfig();

            // Initialize BoreManager
            boreManager = new BoreManager(this, configManager, null);

            // Initialize StorageManager with BoreManager and ConfigManager
            storageManager = new StorageManager(this, boreManager, configManager);

            // Update BoreManager with StorageManager
            boreManager.setStorageManager(storageManager);

            // Register Listener
            new BoreListener(this, boreManager);

            // Register Explosion Protector
            getServer().getPluginManager().registerEvents(
                    new ExplosionProtectionHandler(boreManager),
                    this
            );

            // Register Command
            pluginUpdater = new PluginUpdater(this, configManager);
            pluginUpdater.refreshVersions();
            getCommand("abores").setExecutor(new BoreCommand(this, configManager, boreManager, pluginUpdater));
            getCommand("abores").setTabCompleter(new BoreTabCompleter(configManager, boreManager, pluginUpdater));

            // Update checker
            if (configManager.isUpdateCheckerEnabled()) {
                Updatechecker updateChecker = new Updatechecker(
                        this, configManager,
                        configManager.isUpdateCheckerNotifyAdminsOnJoin());
                if (configManager.isUpdateCheckerNotifyAdminsOnJoin()) {
                    getServer().getPluginManager().registerEvents(updateChecker, this);
                }
                updateChecker.checkAsync();
            } else {
                logConsoleMessage(configManager.getMessage("update-disabled"), false);
            }

            // Print startup banner
            printBanner();

        } catch (Exception e) {
            getLogger().severe("Failed to enable AkrBores plugin: " + e.getMessage());
            e.printStackTrace();
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (boreManager != null) {
            for (Location loc : new ArrayList<>(boreManager.boreLocations.keySet())) {
                Player player = getServer().getPlayer(boreManager.boreLocations.get(loc));
                boreManager.cancelBoreWithReturn(loc, player);
            }
            boreManager.cleanup();
        }
        if (storageManager != null) {
            storageManager.cleanup();
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Banner
    // ──────────────────────────────────────────────────────────────────────────

    private void printBanner() {
        String[] asciiLines = {
                "    _    _          ____",
                "   / \\  | | ___ __ | __ )  ___  _ __ ___  ___",
                "  / _ \\ | |/ / '__||  _ \\ / _ \\| '__/ _ \\/ __|",
                " / ___ \\|   <| |   | |_) | (_) | | |  __/\\__ \\",
                "/_/   \\_\\_|\\_\\_|   |____/ \\___/|_|  \\___||___/"
        };

        getLogger().info("");
        for (String line : asciiLines) {
            logColored(line, 0x084CFB);
        }
        getLogger().info("");
        logColored("  AkrBores - simple minecraft bores plugin", 0x084CFB);
        logColored("         © Akr Plugins 2025 - 2026", 0x084CFB);
        logColored("      [+] Plugin successfully enabled!", 0x55FF55);
        logColored("      [+] Telegram: t.me/pidvalakrg", 0x55FFFF);
        logColored("      [+] YouTube: www.youtube.com/@akrgames9797", 0xFF5555);
        getLogger().info("");
    }

    private void logColored(String message, int rgb) {
        try {
            logWithComponentLogger(message, "info", rgb);
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            getLogger().info(String.format("\u001B[38;2;%d;%d;%dm%s\u001B[0m",
                    (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, message));
        }
    }

    public void logConsoleMessage(String message, boolean warning) {
        try {
            logWithComponentLogger(message, warning ? "warn" : "info", null);
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            String ansiMessage = legacyToAnsi(message);
            if (warning) {
                getLogger().warning(ansiMessage);
            } else {
                getLogger().info(ansiMessage);
            }
        }
    }

    private String legacyToAnsi(String message) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < message.length(); index++) {
            char current = message.charAt(index);
            if (current != '\u00A7' || index + 1 >= message.length()) {
                result.append(current);
                continue;
            }

            char code = Character.toLowerCase(message.charAt(index + 1));
            if (code == 'x' && index + 13 < message.length()) {
                StringBuilder hex = new StringBuilder(6);
                boolean validHex = true;
                for (int digit = 0; digit < 6; digit++) {
                    int sectionIndex = index + 2 + digit * 2;
                    char value = message.charAt(sectionIndex + 1);
                    if (message.charAt(sectionIndex) != '\u00A7' || Character.digit(value, 16) < 0) {
                        validHex = false;
                        break;
                    }
                    hex.append(value);
                }
                if (validHex) {
                    result.append(String.format("\u001B[38;2;%d;%d;%dm",
                            Integer.parseInt(hex.substring(0, 2), 16),
                            Integer.parseInt(hex.substring(2, 4), 16),
                            Integer.parseInt(hex.substring(4, 6), 16)));
                    index += 13;
                    continue;
                }
            }

            Integer rgb = switch (code) {
                case '0' -> 0x000000;
                case '1' -> 0x0000AA;
                case '2' -> 0x00AA00;
                case '3' -> 0x00AAAA;
                case '4' -> 0xAA0000;
                case '5' -> 0xAA00AA;
                case '6' -> 0xFFAA00;
                case '7' -> 0xAAAAAA;
                case '8' -> 0x555555;
                case '9' -> 0x5555FF;
                case 'a' -> 0x55FF55;
                case 'b' -> 0x55FFFF;
                case 'c' -> 0xFF5555;
                case 'd' -> 0xFF55FF;
                case 'e' -> 0xFFFF55;
                case 'f' -> 0xFFFFFF;
                default -> null;
            };
            if (code == 'r') {
                result.append("\u001B[0m");
            } else if (rgb != null) {
                result.append(String.format("\u001B[38;2;%d;%d;%dm",
                        (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF));
            }
            index++;
        }
        return result.append("\u001B[0m").toString();
    }

    private void logWithComponentLogger(String message, String level, Integer rgb)
            throws ReflectiveOperationException {
        ClassLoader classLoader = getClass().getClassLoader();
        Object componentLogger = getClass().getMethod("getComponentLogger").invoke(this);
        Class<?> componentClass = Class.forName("net.kyori.adventure.text.Component", true, classLoader);
        Object component;

        if (rgb == null) {
            Class<?> serializerClass = Class.forName(
                    "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer", true, classLoader);
            Object serializer = serializerClass.getMethod("legacySection").invoke(null);
            component = serializerClass.getMethod("deserialize", String.class).invoke(serializer, message);
        } else {
            Class<?> textColorClass = Class.forName("net.kyori.adventure.text.format.TextColor", true, classLoader);
            Object textColor = textColorClass.getMethod("color", int.class).invoke(null, rgb);
            Object text = componentClass.getMethod("text", String.class).invoke(null, message);
            component = componentClass.getMethod("color", textColorClass).invoke(text, textColor);
        }

        Class<?> componentLoggerClass = Class.forName(
                "net.kyori.adventure.text.logger.slf4j.ComponentLogger", true, classLoader);
        componentLoggerClass.getMethod(level, componentClass).invoke(componentLogger, component);
    }
}
