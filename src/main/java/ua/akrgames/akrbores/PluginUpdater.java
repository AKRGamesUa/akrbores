package ua.akrgames.akrbores;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

public class PluginUpdater {

    private static final int RESOURCE_ID = 133187;
    private static final String API_ROOT = "https://api.spiget.org/v2/resources/" + RESOURCE_ID;
    private static final long MAX_DOWNLOAD_BYTES = 64L * 1024L * 1024L;
    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+(?:\\.[0-9A-Za-z-]+)+(?:\\+[0-9A-Za-z.-]+)?");

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final List<ReleaseVersion> versions = new ArrayList<>();
    private final AtomicBoolean updating = new AtomicBoolean();
    private volatile boolean versionsLoaded;

    public PluginUpdater(JavaPlugin plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
    }

    public void refreshVersions() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                HttpURLConnection connection = openConnection(API_ROOT + "/versions?size=100&sort=-releaseDate");
                try (InputStream input = connection.getInputStream()) {
                    JsonArray response = new JsonParser().parse(
                            new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                    List<ReleaseVersion> fetched = new ArrayList<>();
                    for (JsonElement element : response) {
                        JsonObject version = element.getAsJsonObject();
                        String name = version.get("name").getAsString();
                        String id = version.get("id").getAsString();
                        if (VERSION_PATTERN.matcher(name).matches()) {
                            fetched.add(new ReleaseVersion(name, id));
                        }
                    }
                    synchronized (versions) {
                        versions.clear();
                        versions.addAll(fetched);
                        versionsLoaded = true;
                    }
                } finally {
                    connection.disconnect();
                }
            } catch (Exception exception) {
                plugin.getLogger().warning("Could not load AkrBores versions from Spiget: " + exception.getMessage());
            }
        });
    }

    public List<String> getAvailableVersions() {
        synchronized (versions) {
            List<String> names = new ArrayList<>();
            for (ReleaseVersion version : versions) {
                names.add(version.name);
            }
            return Collections.unmodifiableList(names);
        }
    }

    public boolean isVersionsLoaded() {
        return versionsLoaded;
    }

    public void downloadVersion(String requestedVersion, org.bukkit.command.CommandSender sender) {
        if (!updating.compareAndSet(false, true)) {
            sender.sendMessage(configManager.getMessage("update-in-progress"));
            return;
        }
        ReleaseVersion selected = null;
        synchronized (versions) {
            for (ReleaseVersion version : versions) {
                if (version.name.equalsIgnoreCase(requestedVersion)) {
                    selected = version;
                    break;
                }
            }
        }
        if (selected == null) {
            updating.set(false);
            sender.sendMessage(configManager.getMessage("update-version-not-found"));
            return;
        }
        ReleaseVersion release = selected;
        sender.sendMessage(configManager.getMessage("update-download-started", "%version%", release.name));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String resultKey;
            try {
                stageAndValidate(release);
                resultKey = "update-download-success";
            } catch (Exception exception) {
                plugin.getLogger().warning("AkrBores update download failed: " + exception.getMessage());
                resultKey = "update-download-failed";
            }
            String messageKey = resultKey;
            Bukkit.getScheduler().runTask(plugin, () -> {
                sender.sendMessage(configManager.getMessage(messageKey, "%version%", release.name));
                updating.set(false);
            });
        });
    }

    private void stageAndValidate(ReleaseVersion release) throws Exception {
        Path updateDirectory = plugin.getServer().getUpdateFolderFile().toPath();
        Files.createDirectories(updateDirectory);
        Path stagedFile = Files.createTempFile(updateDirectory, "akrbores-", ".jar.tmp");
        boolean installed = false;
        try {
            HttpURLConnection connection;
            try {
                connection = openConnection(API_ROOT + "/versions/" + release.id + "/download");
            } catch (HttpStatusException exception) {
                if (exception.statusCode != HttpURLConnection.HTTP_FORBIDDEN) {
                    throw exception;
                }
                connection = openConnection("https://www.spigotmc.org/resources/" + RESOURCE_ID
                        + "/download?version=" + release.id);
            }
            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(stagedFile)) {
                byte[] buffer = new byte[8192];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw new IllegalStateException("download exceeds size limit");
                    }
                    output.write(buffer, 0, read);
                }
            } finally {
                connection.disconnect();
            }
            validateJar(stagedFile, release.name);
            Path activePluginJar = Paths.get(plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!Files.isRegularFile(activePluginJar) || !activePluginJar.getFileName().toString().toLowerCase().endsWith(".jar")) {
                throw new IllegalStateException("could not determine active plugin JAR filename");
            }
            Path stagedJar = updateDirectory.resolve(activePluginJar.getFileName().toString());
            Files.move(stagedFile, stagedJar, StandardCopyOption.REPLACE_EXISTING);
            installed = true;
        } finally {
            if (!installed) {
                Files.deleteIfExists(stagedFile);
            }
        }
    }

    private void validateJar(Path jarPath, String expectedVersion) throws Exception {
        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            java.util.jar.JarEntry descriptor = jarFile.getJarEntry("plugin.yml");
            if (descriptor == null) {
                throw new IllegalStateException("download is not a plugin JAR");
            }
            org.bukkit.configuration.file.YamlConfiguration yaml;
            try (InputStream input = jarFile.getInputStream(descriptor)) {
                yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
            }
            String name = yaml.getString("name", "");
            String version = yaml.getString("version", "");
            if (!plugin.getDescription().getName().equalsIgnoreCase(name) || !expectedVersion.equalsIgnoreCase(version)) {
                throw new IllegalStateException("downloaded plugin metadata does not match selected version");
            }
        }
    }

    private HttpURLConnection openConnection(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("User-Agent", "AkrBores/" + plugin.getDescription().getVersion());
        connection.setRequestProperty("Referer", "https://www.spigotmc.org/resources/" + RESOURCE_ID + "/");
        connection.setRequestProperty("Accept", "application/java-archive, application/octet-stream, */*");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        int responseCode = connection.getResponseCode();
        if (responseCode != HttpURLConnection.HTTP_OK) {
            String responseUrl = connection.getURL().toExternalForm();
            connection.disconnect();
            throw new HttpStatusException(responseCode, "HTTP " + responseCode + " from " + responseUrl);
        }
        String host = connection.getURL().getHost().toLowerCase(java.util.Locale.ROOT);
        if (!"api.spiget.org".equals(host) && !"cdn.spiget.org".equals(host)
                && !"www.spigotmc.org".equals(host) && !"spigotmc.org".equals(host)) {
            connection.disconnect();
            throw new IllegalStateException("unexpected download host: " + host);
        }
        return connection;
    }

    private static final class ReleaseVersion {
        private final String name;
        private final String id;

        private ReleaseVersion(String name, String id) {
            this.name = name;
            this.id = id;
        }
    }

    private static final class HttpStatusException extends IllegalStateException {
        private final int statusCode;

        private HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }
}
