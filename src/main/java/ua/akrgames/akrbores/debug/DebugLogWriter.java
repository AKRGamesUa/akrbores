package ua.akrgames.akrbores.debug;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

final class DebugLogWriter implements AutoCloseable {
    private final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(256);
    private final AtomicLong dropped = new AtomicLong();
    private final Thread worker;
    private final Consumer<String> failure;
    private volatile boolean closed;

    DebugLogWriter(Path directory, long maxBytes, int archives, Consumer<String> failure) {
        this.failure = failure;
        worker = new Thread(() -> {
            try {
                Files.createDirectories(directory);
                Path destination = directory.resolve("debug.txt");
                while (!closed || !queue.isEmpty()) {
                    String entry = queue.poll(200, TimeUnit.MILLISECONDS);
                    if (entry == null) continue;
                    long lost = dropped.getAndSet(0);
                    if (lost > 0) entry = "[WARN] Dropped log entries: " + lost + "\n" + entry;
                    byte[] bytes = entry.getBytes(StandardCharsets.UTF_8);
                    if (Files.exists(destination) && Files.size(destination) + bytes.length > maxBytes) {
                        for (int index = archives; index >= 1; index--) {
                            Path source = index == 1 ? destination : directory.resolve("debug." + (index - 1) + ".txt");
                            if (Files.exists(source)) Files.move(source, directory.resolve("debug." + index + ".txt"), StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    Files.write(destination, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                }
            } catch (Exception exception) {
                closed = true;
                failure.accept("Debug file writer stopped: " + exception);
            }
        }, "AkrBores-debug");
        worker.setDaemon(true);
        worker.start();
    }

    void append(String message) {
        if (closed) return;
        String clean = message.replaceAll("\u001B\\[[0-9;]*m", "").replaceAll("(?i)\u00a7[0-9a-fk-orx]", "");
        if (clean.length() > 65536) clean = clean.substring(0, 65536) + "\n[WARN] Entry truncated";
        if (!queue.offer(Instant.now() + " " + clean + "\n")) dropped.incrementAndGet();
    }

    @Override
    public void close() {
        closed = true;
        try {
            worker.join(3000);
            if (worker.isAlive()) failure.accept("Debug writer is still draining after 3 seconds; do not terminate the JVM yet.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
