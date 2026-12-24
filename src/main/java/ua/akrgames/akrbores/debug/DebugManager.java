package ua.akrgames.akrbores.debug;

import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

public final class DebugManager implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Supplier<String> snapshot;
    private volatile DebugLogWriter writer;
    private BukkitTask timer;
    private Handler handler;
    private Handler exceptionHandler;

    public DebugManager(JavaPlugin plugin, Supplier<String> snapshot) {
        this.plugin = plugin;
        this.snapshot = snapshot;
    }

    public void reload() {
        close();
        if (!plugin.getConfig().getBoolean("debug-mode.enabled", false)) return;
        int seconds = Math.max(5, Math.min(86400, plugin.getConfig().getInt("debug-mode.interval-seconds", 60)));
        int megabytes = Math.max(1, Math.min(100, plugin.getConfig().getInt("debug-mode.max-file-size-mb", 5)));
        int archives = Math.max(1, Math.min(20, plugin.getConfig().getInt("debug-mode.max-archives", 3)));
        writer = new DebugLogWriter(plugin.getDataFolder().toPath().resolve("debug_mode"), megabytes * 1024L * 1024L,
                archives, message -> Logger.getLogger("AkrBores-debug-writer").severe(message));
        handler = new Handler() {
            @Override public void publish(LogRecord record) {
                String message = new java.util.logging.SimpleFormatter().formatMessage(record);
                if (record.getThrown() != null) {
                    StringWriter trace = new StringWriter();
                    record.getThrown().printStackTrace(new PrintWriter(trace));
                    message += "\n" + trace;
                }
                log("[" + record.getLevel() + "] " + message);
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        plugin.getLogger().addHandler(handler);
        Handler pluginHandler = handler;
        exceptionHandler = new Handler() {
            @Override public void publish(LogRecord record) {
                if (plugin.getLogger().getName().equals(record.getLoggerName())) return;
                Throwable cause = record.getThrown();
                for (int depth = 0; cause != null && depth < 20; depth++, cause = cause.getCause()) {
                    for (StackTraceElement frame : cause.getStackTrace()) {
                        if (frame.getClassName().startsWith("ua.akrgames.akrbores.")) {
                            pluginHandler.publish(record);
                            return;
                        }
                    }
                }
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        Logger.getLogger("").addHandler(exceptionHandler);
        log("[INFO] Debug enabled; plugin=" + plugin.getDescription().getVersion() + " server="
                + plugin.getServer().getVersion() + " java=" + System.getProperty("java.version")
                + " interval-seconds=" + seconds);
        timer = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            try {
                log("[SNAPSHOT]\n" + DebugValidator.validate(plugin) + snapshot.get());
            } catch (RuntimeException exception) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "Debug snapshot failed", exception);
            }
        }, 1L, seconds * 20L);
    }

    public void log(String message) {
        DebugLogWriter current = writer;
        if (current != null) current.append(message);
    }

    @Override public void close() {
        if (timer != null) { timer.cancel(); timer = null; }
        if (handler != null) { plugin.getLogger().removeHandler(handler); handler = null; }
        if (exceptionHandler != null) { Logger.getLogger("").removeHandler(exceptionHandler); exceptionHandler = null; }
        DebugLogWriter current = writer;
        writer = null;
        if (current != null) {
            current.append("[INFO] Debug session stopped");
            current.close();
        }
    }
}
