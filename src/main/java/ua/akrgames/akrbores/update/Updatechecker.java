package ua.akrgames.akrbores.update;

import ua.akrgames.akrbores.Akrbores;
import ua.akrgames.akrbores.config.ConfigManager;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Checks for plugin updates against the SpigotMC resource API.
 *
 * How it works:
 *   SpigotMC exposes a public REST endpoint for every resource:
 *     https://api.spigotmc.org/legacy/update.php?resource=<RESOURCE_ID>
 *   This returns a plain-text string with the latest version, e.g. "1.3.2".
 *   We compare that against the version declared in plugin.yml and log the
 *   result. No API key or authentication is required.
 *
 * How to find your resource ID:
 *   1. Open your plugin page on SpigotMC, e.g.:
 *        https://www.spigotmc.org/resources/akrbores.XXXXXX/
 *   2. The number at the end of the URL is your resource ID.
 *   3. Set RESOURCE_ID in this file to that number.
 *      It is intentionally hardcoded so server admins cannot tamper with it.
 *
 * config.yml snippet:
 *   update-checker:
 *     enabled: true
 *     notify-admins-on-join: true
 *
 * messages.yml snippet (add under your locale key, e.g. "ua" or "en"):
 *   update-available:    "&a[AkrBores] &fA new version &a%new_version% &fis available! Current: &c%current_version%&f. Download: &bhttps://www.spigotmc.org/resources/%resource_id%/"
 *   update-up-to-date:   "&a[AkrBores] &fPlugin is up to date! (&a%current_version%&f)"
 *   update-check-failed: "&c[AkrBores] &fFailed to check for updates: %error%"
 *   update-disabled:     "&7[AkrBores] Update checker is disabled."
 *   update-notify-join:  "&a[AkrBores] &fA new version &a%new_version% &fis available! Download: &bhttps://www.spigotmc.org/resources/%resource_id%/"
 */
public class Updatechecker implements Listener {

    private static final String API_URL =
            "https://api.spigotmc.org/legacy/update.php?resource=%d";

    /** Your SpigotMC resource ID — hardcoded so server admins cannot change it. */
    private static final int RESOURCE_ID = 133187; // ← replace with your actual SpigotMC resource ID

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final boolean notifyAdminsOnJoin;

    /** Cached result from the last check — null means not yet checked or check failed. */
    private String latestVersion = null;
    private boolean updateAvailable = false;

    public String debugStatus() {
        return "[INFO] Spigot checker latest=" + (latestVersion == null ? "unknown (pending or failed)" : latestVersion)
                + " update-available=" + updateAvailable + "\n";
    }

    public Updatechecker(JavaPlugin plugin, ConfigManager configManager,
                         boolean notifyAdminsOnJoin) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.notifyAdminsOnJoin = notifyAdminsOnJoin;
    }

    /**
     * Runs the version check asynchronously so it never blocks the main thread.
     * Results are logged to console once the HTTP call completes.
     */
    public void checkAsync() {
        new BukkitRunnable() {
            @Override
            public void run() {
                String fetched = fetchLatestVersion();
                // Schedule the result back on the main thread for safe logging/messaging.
                try {
                    new BukkitRunnable() {
                    @Override
                    public void run() {
                        handleResult(fetched);
                    }
                    }.runTask(plugin);
                } catch (org.bukkit.plugin.IllegalPluginAccessException ignored) {
                }
            }
        }.runTaskAsynchronously(plugin);
    }

    // ── HTTP fetch ────────────────────────────────────────────────────────────

    private String fetchLatestVersion() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(String.format(API_URL, RESOURCE_ID));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            // Identify ourselves politely to SpigotMC
            connection.setRequestProperty("User-Agent",
                    "UpdateChecker/" + plugin.getDescription().getVersion()
                            + " (" + plugin.getDescription().getName() + ")");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                return null; // will be treated as a fetch failure
            }

            try (BufferedReader reader =
                         new BufferedReader(new InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                return reader.readLine(); // API returns a single line with the version
            }
        } catch (Exception e) {
            // Return the error message so handleResult can surface it.
            return "ERROR:" + e.getMessage();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    // ── Result handling ───────────────────────────────────────────────────────

    private void handleResult(String fetched) {
        String current = plugin.getDescription().getVersion();

        if (fetched == null) {
            logMessage(configManager.getMessage("update-check-failed",
                    "%error%", "empty response from SpigotMC API"), true);
            return;
        }

        if (fetched.startsWith("ERROR:")) {
            logMessage(configManager.getMessage("update-check-failed",
                    "%error%", fetched.substring(6)), true);
            return;
        }

        latestVersion = fetched.trim();

        if (!latestVersion.equals(current)) {
            updateAvailable = true;
            logMessage(configManager.getMessage("update-available",
                    "%new_version%",     latestVersion,
                    "%current_version%", current,
                    "%resource_id%",     String.valueOf(RESOURCE_ID)), false);
        } else {
            updateAvailable = false;
            logMessage(configManager.getMessage("update-up-to-date",
                    "%current_version%", current), false);
        }
    }

    private void logMessage(String message, boolean warning) {
        if (plugin instanceof Akrbores akrbores) {
            akrbores.logConsoleMessage(message, warning);
        } else if (warning) {
            plugin.getLogger().warning(message);
        } else {
            plugin.getLogger().info(message);
        }
    }

    // ── Admin join notification ───────────────────────────────────────────────

    /**
     * Notifies admins with the akrbores.admin permission when they join,
     * if an update was found during the startup check.
     * Only registered when notify-admins-on-join is true in config.
     */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!notifyAdminsOnJoin || !updateAvailable || latestVersion == null) return;

        Player player = event.getPlayer();
        if (!player.hasPermission("akrbores.admin")) return;

        player.sendMessage(
                configManager.getMessage("update-notify-join",
                        "%new_version%",  latestVersion,
                        "%resource_id%",  String.valueOf(RESOURCE_ID)));
    }
}
