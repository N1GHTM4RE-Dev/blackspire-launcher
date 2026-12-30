package blackspire.launcher.ui;

import blackspire.launcher.core.Http;
import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Laedt Mod-Symbole im Hintergrund und haelt sie im Speicher. Modrinth liefert WebP, das JavaFX nicht kann:
 * WebP wird mit TwelveMonkeys (reines Java) dekodiert, alles andere (PNG, JPG, GIF) direkt von JavaFX.
 */
final class ModSymbole {
    private static final Map<String, Image> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "mod-symbole");
        t.setDaemon(true);
        return t;
    });

    private ModSymbole() {}

    /** Ruft fertig (im FX-Thread) mit dem Bild auf; bei Fehlern gar nicht. */
    static void load(String url, Consumer<Image> fertig) {
        load(url, 48, fertig);
    }

    /** Wie {@link #load(String, Consumer)}, aber hoechstens size Pixel breit (z. B. 640 fuer Karten-Titelbilder). */
    static void load(String url, int size, Consumer<Image> fertig) {
        if (url == null || url.isEmpty()) return;
        String key = size == 48 ? url : url + "#" + size;
        Image cached = CACHE.get(key);
        if (cached != null) { fertig.accept(cached); return; }
        POOL.submit(() -> {
            try {
                byte[] data = Http.getBytes(url);
                Image img = isWebp(data) ? decodeWebp(data, size) : new Image(new ByteArrayInputStream(data), size, size, true, true);
                if (img == null || img.isError()) return;
                CACHE.put(key, img);
                Platform.runLater(() -> fertig.accept(img));
            } catch (Exception ignored) {
                // ohne Symbol weiter
            }
        });
    }

    private static boolean isWebp(byte[] d) {
        return d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P';
    }

    private static Image decodeWebp(byte[] data, int size) throws Exception {
        ImageReader reader = new WebPImageReaderSpi().createReaderInstance(null);
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            reader.setInput(in);
            BufferedImage bi = reader.read(0);
            int max = Math.max(bi.getWidth(), bi.getHeight());
            if (size > 48 && max > size) {
                // grosse Titelbilder verkleinern (spart Speicher und Zeit beim Umkopieren)
                double f = (double) size / max;
                int w = Math.max(1, (int) (bi.getWidth() * f)), h = Math.max(1, (int) (bi.getHeight() * f));
                BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D g = small.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(bi, 0, 0, w, h, null);
                g.dispose();
                bi = small;
            }
            WritableImage out = new WritableImage(bi.getWidth(), bi.getHeight());
            PixelWriter pw = out.getPixelWriter();
            for (int y = 0; y < bi.getHeight(); y++) for (int x = 0; x < bi.getWidth(); x++) pw.setArgb(x, y, bi.getRGB(x, y));
            return out;
        } finally {
            reader.dispose();
        }
    }
}
