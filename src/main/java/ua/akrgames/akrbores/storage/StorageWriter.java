package ua.akrgames.akrbores.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

final class StorageWriter {
    private final Path destination;
    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "AkrBores-storage");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean failed = new AtomicBoolean();
    private Future<?> pending;
    private volatile long lastSaved;
    private volatile boolean lastSaveFailed;

    String debugStatus() {
        return (lastSaveFailed ? "[ERROR] " : "[INFO] ") + "storage busy=" + isBusy()
                + " last-save-failed=" + lastSaveFailed + " last-save="
                + (lastSaved == 0 ? "not saved this session" : java.time.Instant.ofEpochMilli(lastSaved)) + "\n";
    }

    StorageWriter(Path destination, Logger logger) {
        this.destination = destination;
        this.logger = logger;
    }

    boolean isBusy() {
        return pending != null && !pending.isDone();
    }

    boolean consumeFailure() {
        return failed.getAndSet(false);
    }

    void save(String snapshot) {
        pending = executor.submit(() -> {
            try {
                writeAtomically(destination, snapshot);
                lastSaved = System.currentTimeMillis();
                lastSaveFailed = false;
            } catch (IOException exception) {
                failed.set(true);
                lastSaveFailed = true;
                logger.severe("Could not save barrels.yml: " + exception.getMessage());
            }
        });
    }

    void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.severe("Barrel storage is still saving after 10 seconds; do not terminate the JVM yet.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            logger.severe("Interrupted while waiting for barrel storage to finish.");
        }
    }

    static void writeAtomically(Path destination, String snapshot) throws IOException {
        Path directory = destination.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "barrels-", ".tmp");
        try {
            Files.writeString(temporary, snapshot, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
