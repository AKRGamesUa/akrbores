package ua.akrgames.akrbores.progress;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.bore.BoreProgress;
import ua.akrgames.akrbores.config.ConfigManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.lang.reflect.Method;

public final class ProgressManager implements Listener {
    private static final Method PAPER_ACTION_BAR = findPaperActionBar();
    private final JavaPlugin plugin;
    private final BoreManager boreManager;
    private final ConfigManager configManager;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private BukkitTask task;
    private Display display = Display.BOSSBAR;
    private BarColor color = BarColor.GREEN;
    private BarStyle style = BarStyle.SOLID;
    private int interval;
    private int chatInterval;
    private long ticks;

    public String debugStatus() {
        boolean running = task != null && !task.isCancelled();
        return (!sessions.isEmpty() && !running ? "[ERROR] " : "[INFO] ")
                + "progress display=" + display + " watchers=" + sessions.size() + " timer=" + running
                + " actionbar-api=" + (PAPER_ACTION_BAR == null ? "Spigot" : "Paper") + "\n";
    }

    public ProgressManager(JavaPlugin plugin, BoreManager boreManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.boreManager = boreManager;
        this.configManager = configManager;
        reload();
    }

    public void reload() {
        for (Map.Entry<UUID, Session> entry : sessions.entrySet()) {
            clearDisplay(entry.getKey(), entry.getValue());
        }
        stopTimer();
        display = setting(Display.class, "display", Display.BOSSBAR);
        color = setting(BarColor.class, "bossbar-color", BarColor.GREEN);
        style = setting(BarStyle.class, "bossbar-style", BarStyle.SOLID);
        interval = Math.max(1, Math.min(1200, plugin.getConfig().getInt("progress.update-interval-ticks", 20)));
        if (display == Display.ACTIONBAR) interval = Math.min(interval, 20);
        chatInterval = Math.max(interval, Math.min(72000, plugin.getConfig().getInt("progress.chat-interval-ticks", 100)));
        for (Session session : sessions.values()) {
            session.lastMessage = null;
            session.lastChatTick = ticks - chatInterval;
        }
        if (!sessions.isEmpty()) {
            refresh();
            startTimer();
        }
    }

    public void toggle(Player player) {
        UUID playerId = player.getUniqueId();
        if (sessions.containsKey(playerId)) {
            remove(playerId);
            tell(player, "progress-disabled");
            return;
        }
        if (!boreManager.getProgressByOwner().containsKey(playerId)) {
            tell(player, "progress-no-bores");
            return;
        }
        Session session = new Session();
        session.lastChatTick = ticks - chatInterval;
        sessions.put(playerId, session);
        tell(player, "progress-enabled");
        refresh();
        startTimer();
    }

    private void startTimer() {
        if (task == null && !sessions.isEmpty()) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                ticks += interval;
                refresh();
            }, interval, interval);
        }
    }

    private void refresh() {
        Map<UUID, BoreProgress> progress = boreManager.getProgressByOwner();
        for (UUID playerId : new ArrayList<>(sessions.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline() || !player.hasPermission("akrbores.progressbar")) {
                remove(playerId);
                continue;
            }
            BoreProgress current = progress.get(playerId);
            if (current == null) {
                remove(playerId);
                tell(player, "progress-ended");
                continue;
            }
            Session session = sessions.get(playerId);
            String message = configManager.getMessage("progress-display",
                    "%progress%", String.format(Locale.ROOT, "%.2f", current.fraction() * 100.0),
                    "%bores%", Integer.toString(current.bores()));
            switch (display) {
                case BOSSBAR -> {
                    if (message.isEmpty()) {
                        clearDisplay(playerId, session);
                        break;
                    }
                    if (session.bar == null) {
                        session.bar = Bukkit.createBossBar(message, color, style);
                        session.bar.addPlayer(player);
                    }
                    if (!message.equals(session.bar.getTitle())) session.bar.setTitle(message);
                    if (session.bar.getProgress() != current.fraction()) session.bar.setProgress(current.fraction());
                }
                case ACTIONBAR -> sendActionBar(player, message);
                case CHAT -> {
                    if (ticks - session.lastChatTick >= chatInterval && !message.equals(session.lastMessage)) {
                        if (!message.isEmpty()) player.sendMessage(message);
                        session.lastMessage = message;
                        session.lastChatTick = ticks;
                    }
                }
            }
        }
    }

    private void remove(UUID playerId) {
        Session session = sessions.remove(playerId);
        if (session != null) clearDisplay(playerId, session);
        if (sessions.isEmpty()) stopTimer();
    }

    private void clearDisplay(UUID playerId, Session session) {
        if (session.bar != null) {
            session.bar.removeAll();
            session.bar = null;
        }
        Player player = Bukkit.getPlayer(playerId);
        if (display == Display.ACTIONBAR && player != null) sendActionBar(player, "");
    }

    private static void sendActionBar(Player player, String message) {
        if (PAPER_ACTION_BAR != null) {
            try {
                PAPER_ACTION_BAR.invoke(player, message);
                return;
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Could not send Paper actionbar", exception);
            }
        }
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(message));
    }

    private static Method findPaperActionBar() {
        try {
            return Player.class.getMethod("sendActionBar", String.class);
        } catch (NoSuchMethodException exception) {
            return null;
        }
    }

    private void tell(Player player, String key) {
        String message = configManager.getMessage(key);
        if (!message.isEmpty()) player.sendMessage(message);
    }

    private <Value extends Enum<Value>> Value setting(Class<Value> type, String key, Value fallback) {
        try {
            return Enum.valueOf(type, plugin.getConfig().getString("progress." + key, fallback.name())
                    .trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Invalid progress." + key + "; using " + fallback.name());
            return fallback;
        }
    }

    private void stopTimer() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        remove(event.getPlayer().getUniqueId());
    }

    public void cleanup() {
        for (UUID playerId : new ArrayList<>(sessions.keySet())) remove(playerId);
        stopTimer();
    }

    private enum Display { BOSSBAR, ACTIONBAR, CHAT }

    private static final class Session {
        private BossBar bar;
        private String lastMessage;
        private long lastChatTick;
    }
}
