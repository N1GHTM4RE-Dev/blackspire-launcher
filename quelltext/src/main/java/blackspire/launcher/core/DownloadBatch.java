package blackspire.launcher.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/** Viele Dateien parallel laden (8 gleichzeitig), Fortschritt nach Anzahl. */
public final class DownloadBatch {
    public record Item(String url, Path target, String sha1, long size) {}

    private final List<Item> items = new ArrayList<>();

    public void add(String url, Path target, String sha1, long size) {
        items.add(new Item(url, target, sha1, size));
    }

    public int size() { return items.size(); }

    public void run(Progress progress) throws IOException {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        AtomicLong done = new AtomicLong();
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Item it : items) {
                futures.add(pool.submit(() -> {
                    Http.download(it.url(), it.target(), it.sha1(), it.size());
                    progress.progress(done.incrementAndGet(), items.size());
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable c = e.getCause();
                    throw c instanceof IOException io ? io : new IOException(c);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Abgebrochen", e);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
