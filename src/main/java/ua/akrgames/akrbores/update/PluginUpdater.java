package ua.akrgames.akrbores.update;

import ua.akrgames.akrbores.config.ConfigManager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PluginUpdater {

    private static final String API_BASE = "https://api.github.com/repos/AKRGamesUa/akrbores/releases";
    private static final String RELEASES_API = API_BASE + "?per_page=100";
    private static final String LATEST_API = API_BASE + "/latest";
    private static final long MAX_JAR_SIZE = 64L * 1024L * 1024L;
    private static final Pattern ASSET_PATTERN = Pattern.compile(
            "(?i)^akrbores-([0-9]+(?:\\.[0-9]+)+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?(?:\\+[0-9A-Za-z.-]+)?)\\.jar$");
    private static final String USER_AGENT = "AkrBores-Updater (https://github.com/AKRGamesUa/akrbores)";

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final AtomicBoolean installing = new AtomicBoolean();
    private volatile List<Release> releases = Collections.emptyList();
    private volatile Release latestRelease;
    private volatile boolean releasesLoaded;

    public String debugStatus() {
        return "[INFO] updater releases-loaded=" + releasesLoaded + " releases=" + releases.size()
                + " refreshing=" + refreshing.get() + " installing=" + installing.get() + "\n";
    }

    public PluginUpdater(JavaPlugin plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
    }

    public void refreshVersions() {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                List<Release> fetchedReleases = fetchReleases();
                Release fetchedLatest = fetchLatestRelease();
                releases = Collections.unmodifiableList(fetchedReleases);
                latestRelease = fetchedLatest;
                releasesLoaded = true;
            } catch (Exception exception) {
                plugin.getLogger().warning("Could not load AkrBores releases: " + exception.getMessage());
            } finally {
                refreshing.set(false);
            }
        });
    }

    public boolean isVersionsLoaded() {
        return releasesLoaded;
    }

    public List<String> getAvailableDowngradeVersions() {
        List<String> olderVersions = new ArrayList<>();
        String currentVersion = plugin.getDescription().getVersion();
        for (Release release : releases) {
            if (compareVersions(release.version, currentVersion) < 0) {
                olderVersions.add(release.version);
            }
        }
        return Collections.unmodifiableList(olderVersions);
    }

    public void updateToLatest(CommandSender sender) {
        if (!releasesLoaded || latestRelease == null) {
            sender.sendMessage(configManager.getMessage("update-versions-loading"));
            refreshVersions();
            return;
        }
        String currentVersion = plugin.getDescription().getVersion();
        if (compareVersions(latestRelease.version, currentVersion) <= 0) {
            sender.sendMessage(configManager.getMessage("updater-already-current", "%version%", currentVersion));
            return;
        }
        scheduleInstall(latestRelease, sender);
    }

    public void downgradeToVersion(String requestedVersion, CommandSender sender) {
        if (!releasesLoaded) {
            sender.sendMessage(configManager.getMessage("update-versions-loading"));
            refreshVersions();
            return;
        }
        Release selected = null;
        for (Release release : releases) {
            if (release.version.equalsIgnoreCase(requestedVersion)) {
                selected = release;
                break;
            }
        }
        if (selected == null || compareVersions(selected.version, plugin.getDescription().getVersion()) >= 0) {
            sender.sendMessage(configManager.getMessage("downgrade-version-not-older"));
            return;
        }
        scheduleInstall(selected, sender);
    }

    private void scheduleInstall(Release release, CommandSender sender) {
        if (!installing.compareAndSet(false, true)) {
            sender.sendMessage(configManager.getMessage("update-in-progress"));
            return;
        }
        sender.sendMessage(configManager.getMessage("update-download-started", "%version%", release.version));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String resultMessage;
            try {
                stageRelease(release);
                resultMessage = "update-download-success";
            } catch (Exception exception) {
                plugin.getLogger().warning("AkrBores install preparation failed for " + release.version
                        + ": " + exception.getMessage());
                resultMessage = "update-download-failed";
            }
            String messageKey = resultMessage;
            try {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        sender.sendMessage(configManager.getMessage(messageKey, "%version%", release.version));
                    } finally {
                        installing.set(false);
                    }
                });
            } catch (org.bukkit.plugin.IllegalPluginAccessException ignored) {
                installing.set(false);
            }
        });
    }

    private List<Release> fetchReleases() throws Exception {
        HttpURLConnection connection = openConnection(RELEASES_API);
        try (InputStream input = connection.getInputStream();
             InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            JsonArray response = new JsonParser().parse(reader).getAsJsonArray();
            List<Release> fetched = new ArrayList<>();
            for (JsonElement element : response) {
                JsonObject release = element.getAsJsonObject();
                if (release.get("draft").getAsBoolean()) {
                    continue;
                }
                fetched.addAll(parseAssets(release));
            }
            return fetched;
        } finally {
            connection.disconnect();
        }
    }

    private Release fetchLatestRelease() throws Exception {
        HttpURLConnection connection = openConnection(LATEST_API);
        try (InputStream input = connection.getInputStream();
             InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            List<Release> latest = parseAssets(new JsonParser().parse(reader).getAsJsonObject());
            if (latest.isEmpty()) {
                throw new IllegalStateException("latest release has no asset named akrbores-<version>.jar");
            }
            return latest.get(0);
        } finally {
            connection.disconnect();
        }
    }

    private List<Release> parseAssets(JsonObject release) {
        List<Release> parsed = new ArrayList<>();
        JsonArray assets = release.getAsJsonArray("assets");
        if (assets == null) {
            return parsed;
        }
        for (JsonElement element : assets) {
            JsonObject asset = element.getAsJsonObject();
            String assetName = asset.get("name").getAsString();
            Matcher matcher = ASSET_PATTERN.matcher(assetName);
            if (matcher.matches()) {
                parsed.add(new Release(matcher.group(1), assetName,
                        asset.get("browser_download_url").getAsString()));
            }
        }
        return parsed;
    }

    private void stageRelease(Release release) throws Exception {
        Path updateDirectory = plugin.getServer().getUpdateFolderFile().toPath();
        Files.createDirectories(updateDirectory);
        Path activeJar = new java.io.File(plugin.getClass().getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toPath();
        if (!Files.isRegularFile(activeJar)
                || !activeJar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IllegalStateException("cannot determine the active plugin JAR path");
        }

        Path temporaryJar = Files.createTempFile(updateDirectory, "akrbores-download-", ".part");
        boolean moved = false;
        try {
            downloadAsset(release.downloadUrl, temporaryJar);
            validateJar(temporaryJar, release.version);
            Path replacementJar = updateDirectory.resolve(activeJar.getFileName().toString());
            try {
                Files.move(temporaryJar, replacementJar, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryJar, replacementJar, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
            removeStaleAkrBoresUpdates(updateDirectory, replacementJar);
        } finally {
            if (!moved) {
                Files.deleteIfExists(temporaryJar);
            }
        }
    }

    private void downloadAsset(String downloadUrl, Path destination) throws Exception {
        HttpURLConnection connection = openConnection(downloadUrl);
        try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            long bytesDownloaded = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                bytesDownloaded += count;
                if (bytesDownloaded > MAX_JAR_SIZE) {
                    throw new IllegalStateException("download exceeds the 64 MiB limit");
                }
                output.write(buffer, 0, count);
            }
        } finally {
            connection.disconnect();
        }
    }

    private void validateJar(Path jarPath, String expectedVersion) throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry descriptor = jar.getJarEntry("plugin.yml");
            if (descriptor == null) {
                throw new IllegalStateException("download is not a Bukkit plugin JAR");
            }
            YamlConfiguration metadata;
            try (InputStream input = jar.getInputStream(descriptor);
                 InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                metadata = YamlConfiguration.loadConfiguration(reader);
            }
            if (!plugin.getDescription().getName().equalsIgnoreCase(metadata.getString("name", ""))
                    || !expectedVersion.equalsIgnoreCase(metadata.getString("version", ""))) {
                throw new IllegalStateException("JAR plugin.yml does not match the selected plugin version");
            }
        }
    }

    private void removeStaleAkrBoresUpdates(Path updateDirectory, Path replacementJar) {
        try (java.util.stream.Stream<Path> files = Files.list(updateDirectory)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> !path.equals(replacementJar))
                    .filter(path -> ASSET_PATTERN.matcher(path.getFileName().toString()).matches())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (Exception exception) {
                            plugin.getLogger().warning("Could not remove stale updater file "
                                    + path.getFileName() + ": " + exception.getMessage());
                        }
                    });
        } catch (Exception exception) {
            plugin.getLogger().warning("Could not clean stale updater files: " + exception.getMessage());
        }
    }

    private HttpURLConnection openConnection(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream, */*");
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        int status = connection.getResponseCode();
        if (status != HttpURLConnection.HTTP_OK) {
            String responseUrl = connection.getURL().toExternalForm();
            connection.disconnect();
            throw new IllegalStateException("GitHub returned HTTP " + status + " from " + responseUrl);
        }
        String host = connection.getURL().getHost().toLowerCase(Locale.ROOT);
        if (!"api.github.com".equals(host) && !"github.com".equals(host)
                && !"release-assets.githubusercontent.com".equals(host)
                && !"objects.githubusercontent.com".equals(host)) {
            connection.disconnect();
            throw new IllegalStateException("unexpected GitHub download host: " + host);
        }
        return connection;
    }

    private int compareVersions(String first, String second) {
        String firstWithoutBuild = first.split("\\+", 2)[0];
        String secondWithoutBuild = second.split("\\+", 2)[0];
        String[] firstParts = firstWithoutBuild.split("-", 2);
        String[] secondParts = secondWithoutBuild.split("-", 2);
        String[] firstNumbers = firstParts[0].split("\\.");
        String[] secondNumbers = secondParts[0].split("\\.");
        int partCount = Math.max(firstNumbers.length, secondNumbers.length);
        for (int index = 0; index < partCount; index++) {
            BigInteger firstNumber = index < firstNumbers.length
                    ? new BigInteger(firstNumbers[index]) : BigInteger.ZERO;
            BigInteger secondNumber = index < secondNumbers.length
                    ? new BigInteger(secondNumbers[index]) : BigInteger.ZERO;
            int comparison = firstNumber.compareTo(secondNumber);
            if (comparison != 0) {
                return comparison;
            }
        }
        if (firstParts.length == 1 && secondParts.length > 1) {
            return 1;
        }
        if (firstParts.length > 1 && secondParts.length == 1) {
            return -1;
        }
        if (firstParts.length > 1) {
            return firstParts[1].compareToIgnoreCase(secondParts[1]);
        }
        return 0;
    }

    private static final class Release {
        private final String version;
        private final String assetName;
        private final String downloadUrl;

        private Release(String version, String assetName, String downloadUrl) {
            this.version = version;
            this.assetName = assetName;
            this.downloadUrl = downloadUrl;
        }
    }
}
