package ua.akrgames.akrbores.debug;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;

final class DebugValidator {
    private DebugValidator() { }

    static String validate(JavaPlugin plugin) {
        StringBuilder report = new StringBuilder();
        ConfigurationSection config = plugin.getConfig();
        range(report, config, "debug-mode.interval-seconds", 5, 86400);
        range(report, config, "debug-mode.max-file-size-mb", 1, 100);
        range(report, config, "debug-mode.max-archives", 1, 20);
        range(report, config, "lag-protection.check-interval-ticks", 20, 1200);
        range(report, config, "lag-protection.minimum-active-bores", 1, Integer.MAX_VALUE);
        range(report, config, "lag-protection.activate-below-tps", 1, 19.9);
        range(report, config, "lag-protection.recover-at-tps", 1, 20);
        range(report, config, "lag-protection.activate-above-mspt", 1, 10000);
        range(report, config, "lag-protection.recover-below-mspt", 0.1, 10000);
        range(report, config, "lag-protection.activation-samples", 1, 120);
        range(report, config, "lag-protection.recovery-samples", 1, 120);
        range(report, config, "lag-protection.slowdown-multiplier", 2, 100);
        range(report, config, "lag-protection.max-blocks-per-second", 0.05, 20);
        range(report, config, "lag-protection.particle-density-limit", 0, 1000);
        range(report, config, "lag-protection.particle-count-limit", 0, 1000);
        if (config.getDouble("lag-protection.recover-at-tps", 19.5) <= config.getDouble("lag-protection.activate-below-tps", 18)
                || config.getDouble("lag-protection.recover-below-mspt", 40) >= config.getDouble("lag-protection.activate-above-mspt", 50))
            report.append("[WARN] Lag recovery thresholds overlap activation thresholds; runtime adjusts them\n");
        ConfigurationSection bores = config.getConfigurationSection("bores");
        if (bores == null) report.append("[ERROR] Missing bores section\n");
        else for (String id : bores.getKeys(false)) {
            ConfigurationSection bore = bores.getConfigurationSection(id);
            if (bore == null) { report.append("[ERROR] Invalid bore section: ").append(id).append('\n'); continue; }
            String prefix = "bores." + id + ".";
            material(report, prefix + "bore-block", bore.getString("bore-block", "FURNACE"), true);
            material(report, prefix + "markup-block", bore.getString("markup-block", "COBBLESTONE"), true);
            for (String key : new String[]{"center-particle", "stand-particle"}) {
                String value = bore.getString(key, key.equals("center-particle") ? "FLAME" : "SMOKE_NORMAL");
                try {
                    Particle particle = Particle.valueOf(value);
                    if (particle.getDataType() != Void.class) report.append("[ERROR] ").append(prefix).append(key)
                            .append('=').append(value).append(" requires data ").append(particle.getDataType().getSimpleName())
                            .append("; plugin spawns particles without data\n");
                    else report.append("[OK] ").append(prefix).append(key).append('=').append(value).append('\n');
                } catch (IllegalArgumentException exception) {
                    report.append("[ERROR] ").append(prefix).append(key).append('=').append(value).append(" is not a particle ID on this server\n");
                }
            }
            String sound = bore.getString("break-sound", "BLOCK_STONE_BREAK");
            try {
                Object resolved = Sound.class.getMethod("valueOf", String.class).invoke(null, sound);
                report.append(resolved == null ? "[ERROR] " : "[OK] ").append(prefix).append("break-sound=").append(sound).append('\n');
            } catch (ReflectiveOperationException | IllegalArgumentException exception) {
                report.append("[ERROR] ").append(prefix).append("break-sound=").append(sound).append(" cannot resolve on this server\n");
            }
            for (String key : new String[]{"dig-speed", "dig-area-x", "dig-area-y", "dig-area-z", "markup-size-x", "markup-size-z"}) {
                if (bore.contains(key) && (!bore.isInt(key) || bore.getInt(key) <= 0))
                    report.append("[ERROR] ").append(prefix).append(key).append(" must be a positive integer\n");
            }
            for (String key : new String[]{"particle-density", "particle-count", "particle-speed", "stand-height-offset", "progress-hologram-y-offset", "blocks-hologram-y-offset"}) {
                Object value = bore.get(key);
                if (value != null && (!(value instanceof Number) || !Double.isFinite(((Number) value).doubleValue())
                        || (key.startsWith("particle-") && ((Number) value).doubleValue() < 0)))
                    report.append("[ERROR] ").append(prefix).append(key).append(" has invalid numeric value\n");
            }
            for (String key : new String[]{"barrel-size", "gui-size"}) {
                int size = bore.getInt(key, 27);
                if (size < 9 || size > 54 || size % 9 != 0) report.append("[ERROR] ").append(prefix).append(key).append(" must be 9..54, multiple of 9\n");
            }
            for (String key : new String[]{"head-texture", "bore-drill-texture"}) {
                if (!bore.contains(key)) continue;
                try {
                    String json = new String(Base64.getDecoder().decode(bore.getString(key, "")), StandardCharsets.UTF_8);
                    String url = new JsonParser().parse(json).getAsJsonObject().getAsJsonObject("textures")
                            .getAsJsonObject("SKIN").get("url").getAsString();
                    java.net.URI uri = java.net.URI.create(url);
                    if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
                            || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))) throw new IllegalArgumentException();
                } catch (RuntimeException exception) {
                    report.append("[ERROR] ").append(prefix).append(key).append(" invalid Base64 texture JSON / skin URL\n");
                }
            }
            ConfigurationSection items = bore.getConfigurationSection("gui-items");
            if (items != null) for (String slot : items.getKeys(false)) {
                String path = prefix + "gui-items." + slot;
                try {
                    int index = Integer.parseInt(slot);
                    if (index < 0 || index >= bore.getInt("gui-size", 27)) throw new IllegalArgumentException();
                } catch (IllegalArgumentException exception) { report.append("[ERROR] ").append(path).append(" invalid GUI slot\n"); }
                material(report, path + ".material", items.getString(slot + ".material", "STONE"), false);
                String action = items.getString(slot + ".action", "none");
                if (!java.util.Set.of("none", "start-dig", "cancel-digging", "pause-digging").contains(action))
                    report.append("[WARN] ").append(path).append(".action=").append(action).append(" unknown action\n");
            }
        }
        checkEnum(report, config, "progress.bossbar-color", org.bukkit.boss.BarColor.class, "GREEN");
        checkEnum(report, config, "progress.bossbar-style", org.bukkit.boss.BarStyle.class, "SOLID");
        if (!java.util.Set.of("BOSSBAR", "ACTIONBAR", "CHAT").contains(config.getString("progress.display", "BOSSBAR").toUpperCase(java.util.Locale.ROOT)))
            report.append("[WARN] Invalid progress.display; runtime uses fallback\n");
        if (plugin.getCommand("abores") == null || plugin.getCommand("abores").getExecutor() == null)
            report.append("[ERROR] /abores command not registered\n");
        report.append("[INFO] registered-listeners=").append(org.bukkit.event.HandlerList.getRegisteredListeners(plugin).size()).append('\n');
        org.bukkit.plugin.Plugin worldGuard = plugin.getServer().getPluginManager().getPlugin("WorldGuard");
        report.append("[INFO] WorldGuard=").append(worldGuard == null ? "absent (optional)" : worldGuard.isEnabled()).append('\n');
        return report.toString();
    }

    private static <Value extends Enum<Value>> void checkEnum(StringBuilder report, ConfigurationSection config, String path, Class<Value> type, String fallback) {
        try { Enum.valueOf(type, config.getString(path, fallback).toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException exception) { report.append("[WARN] ").append(path).append(" invalid enum value\n"); }
    }

    private static void material(StringBuilder report, String path, String id, boolean block) {
        Material material = Material.getMaterial(id);
        boolean valid = material != null && (block ? material.isBlock() && !material.isAir() : material.isItem());
        report.append(valid ? "[OK] " : "[ERROR] ").append(path).append('=').append(id)
                .append(valid ? "\n" : " is not a valid " + (block ? "block" : "item") + " on this server\n");
    }

    private static void range(StringBuilder report, ConfigurationSection config, String path, double minimum, double maximum) {
        Object value = config.get(path);
        if (value != null && (!(value instanceof Number) || !Double.isFinite(((Number) value).doubleValue())
                || ((Number) value).doubleValue() < minimum || ((Number) value).doubleValue() > maximum))
            report.append("[WARN] ").append(path).append(" expected ").append(minimum).append("..").append(maximum)
                    .append("; runtime uses bounded/default value\n");
    }
}
