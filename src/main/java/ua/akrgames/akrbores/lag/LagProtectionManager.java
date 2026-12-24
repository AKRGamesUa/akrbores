package ua.akrgames.akrbores.lag;

import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.ConfigManager;

import org.bukkit.Server;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class LagProtectionManager {
    private final JavaPlugin plugin;
    private final BoreManager boreManager;
    private final ConfigManager configManager;
    private final Method tpsMethod;
    private final Method msptMethod;
    private final Set<UUID> notifiedPlayers = new HashSet<>();
    private BukkitTask monitor;
    private LagProtectionState state;
    private int intervalTicks;
    private int minimumActiveBores;
    private int slowdownMultiplier;
    private int minimumStepTicks;
    private int particleDensityLimit;
    private int particleCountLimit;
    private boolean notificationsEnabled;
    private boolean notifyOwners;
    private boolean notifyAdmins;
    private boolean notifyPermission;
    private long lastSampleNanos;
    private double lastTps = 20.0;
    private double lastMspt = Double.NaN;

    public String debugStatus() {
        return "[INFO] lag-monitor=" + (monitor != null && !monitor.isCancelled())
                + " active-digging-bores=" + boreManager.getActiveDiggingBoreCount()
                + " minimum-active-bores=" + minimumActiveBores
                + " throttled=" + isThrottled() + " tps=" + (monitor == null ? "unknown" : lastTps)
                + " mspt=" + (monitor == null || !Double.isFinite(lastMspt) ? "unavailable" : lastMspt) + "\n";
    }

    public LagProtectionManager(JavaPlugin plugin, BoreManager boreManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.boreManager = boreManager;
        this.configManager = configManager;
        tpsMethod = findMetric("getTPS");
        msptMethod = findMetric("getAverageTickTime");
    }

    public void reload() {
        boolean wasThrottled = isThrottled();
        if (monitor != null) {
            monitor.cancel();
            monitor = null;
        }
        FileConfiguration config = plugin.getConfig();
        notificationsEnabled = config.getBoolean("lag-protection.notifications.enabled", true);
        notifyOwners = config.getBoolean("lag-protection.notifications.bore-owners", true);
        notifyAdmins = config.getBoolean("lag-protection.notifications.admins", true);
        notifyPermission = config.getBoolean("lag-protection.notifications.permission-holders", true);
        boolean enabled = config.getBoolean("lag-protection.enabled", true);
        minimumActiveBores = (int) setting("minimum-active-bores", 1, 1, Integer.MAX_VALUE);
        boolean enoughActiveBores = boreManager.getActiveDiggingBoreCount() >= minimumActiveBores;
        double lowTps = setting("activate-below-tps", 18.0, 1.0, 19.9);
        double highMspt = setting("activate-above-mspt", 50.0, 1.0, 10000.0);
        state = new LagProtectionState(lowTps, highMspt,
                setting("recover-at-tps", 19.5, lowTps + 0.1, 20.0),
                setting("recover-below-mspt", 40.0, 0.1, highMspt - 0.1),
                (int) setting("activation-samples", 3, 1, 120),
                (int) setting("recovery-samples", 6, 1, 120), wasThrottled && enabled && enoughActiveBores);
        intervalTicks = (int) setting("check-interval-ticks", 100, 20, 1200);
        slowdownMultiplier = (int) setting("slowdown-multiplier", 4, 2, 100);
        minimumStepTicks = (int) Math.ceil(20.0 / setting("max-blocks-per-second", 1.0, 0.05, 20.0));
        particleDensityLimit = (int) setting("particle-density-limit", 1, 0, 1000);
        particleCountLimit = (int) setting("particle-count-limit", 1, 0, 1000);
        if (wasThrottled && !isThrottled()) {
            notifyPlayers("lag-protection-restored", false);
            notifiedPlayers.clear();
        }
        if (!enabled) {
            notifiedPlayers.clear();
            return;
        }
        lastSampleNanos = System.nanoTime();
        monitor = plugin.getServer().getScheduler().runTaskTimer(plugin, this::sample, intervalTicks, intervalTicks);
    }

    public void stop() {
        if (monitor != null) {
            monitor.cancel();
            monitor = null;
        }
        state = null;
        notifiedPlayers.clear();
    }

    public boolean isThrottled() {
        return state != null && state.isThrottled();
    }

    public int getWorkIntervalTicks(int normalInterval) {
        return isThrottled() ? Math.max(normalInterval * slowdownMultiplier, minimumStepTicks) : normalInterval;
    }

    public int getParticleDensity(int configured) {
        return isThrottled() ? Math.max(0, Math.min(configured, particleDensityLimit)) : configured;
    }

    public int getParticleCount(int configured) {
        return isThrottled() ? Math.max(0, Math.min(configured, particleCountLimit)) : configured;
    }

    private void sample() {
        long now = System.nanoTime();
        double intervalTps = Math.min(20.0, intervalTicks * 1_000_000_000.0 / Math.max(1L, now - lastSampleNanos));
        lastSampleNanos = now;
        lastTps = intervalTps;
        lastMspt = Double.NaN;
        try {
            if (tpsMethod != null) {
                double[] values = (double[]) tpsMethod.invoke(plugin.getServer());
                if (values.length > 0 && Double.isFinite(values[0]) && values[0] > 0) {
                    lastTps = Math.min(intervalTps, values[0]);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        try {
            if (msptMethod != null) {
                double value = ((Number) msptMethod.invoke(plugin.getServer())).doubleValue();
                if (Double.isFinite(value) && value >= 0) {
                    lastMspt = value;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        boolean changed = state.sample(lastTps, lastMspt,
                boreManager.getActiveDiggingBoreCount() >= minimumActiveBores);
        if (changed) {
            notifiedPlayers.clear();
            notifyPlayers(isThrottled() ? "lag-protection-activated" : "lag-protection-restored", isThrottled());
        } else if (isThrottled()) {
            notifyPlayers("lag-protection-activated", true);
        }
    }

    private void notifyPlayers(String messageKey, boolean deduplicate) {
        if (!notificationsEnabled) {
            return;
        }
        Set<UUID> owners = notifyOwners ? boreManager.getActiveBoreOwners() : java.util.Collections.emptySet();
        String message = configManager.getMessage(messageKey,
                "%tps%", String.format(Locale.ROOT, "%.2f", lastTps),
                "%mspt%", Double.isFinite(lastMspt) ? String.format(Locale.ROOT, "%.2f", lastMspt) : "N/A");
        if (message.isEmpty()) {
            return;
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            boolean recipient = owners.contains(player.getUniqueId())
                    || (notifyAdmins && (player.isOp() || player.hasPermission("akrbores.admin")))
                    || (notifyPermission && player.hasPermission("akrbores.lagnotify"));
            if (recipient && (!deduplicate || notifiedPlayers.add(player.getUniqueId()))) {
                player.sendMessage(message);
            }
        }
    }

    private double setting(String key, double fallback, double minimum, double maximum) {
        double value = plugin.getConfig().getDouble("lag-protection." + key, fallback);
        return Math.max(minimum, Math.min(maximum, Double.isFinite(value) ? value : fallback));
    }

    private Method findMetric(String name) {
        try {
            return Server.class.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            try {
                return plugin.getServer().getClass().getMethod(name);
            } catch (NoSuchMethodException unavailable) {
                return null;
            }
        }
    }
}
