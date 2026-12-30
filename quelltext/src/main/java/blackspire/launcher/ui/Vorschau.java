package blackspire.launcher.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.transform.Transform;
import javafx.stage.Stage;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Entwickler-Werkzeug (seit 0.13.0): speichert jede Seite als PNG, um sie mit den Designvorgaben in
 * design/v3/REFERENZEN zu vergleichen. Start:
 *   java -Dblackspire.vorschau=<ordner> [-Dblackspire.vorschau.groesse=1672x941] [-Dblackspire.vorschau.skala=1]
 *        [-Dblackspire.vorschau.nur=dashboard,bibliothek]
 *        -Dblackspire.launcher.dir=<testordner> -jar BlackSpire-Launcher.jar
 * Die Seiten werden nacheinander geoeffnet, nach einer Wartezeit (Bilder, Modrinth) fotografiert, dann endet der Launcher.
 */
final class Vorschau {
    private Vorschau() {}

    static boolean aktiv() {
        return System.getProperty("blackspire.vorschau") != null;
    }

    static double[] groesse() {
        String g = System.getProperty("blackspire.vorschau.groesse", "1672x941");
        String[] p = g.split("x");
        return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
    }

    /** Ein Schritt: oeffnen, dann warten bis fertig() (frühestens min, spätestens max Sekunden), dann fotografieren. */
    record Schritt(String name, Runnable oeffnen, java.util.function.BooleanSupplier fertig, double min, double max) {}

    static void run(Stage stage, List<Schritt> schritte) {
        File dir = new File(System.getProperty("blackspire.vorschau"));
        dir.mkdirs();
        double skala = Double.parseDouble(System.getProperty("blackspire.vorschau.skala", "1"));
        List<Schritt> todo = new ArrayList<>(schritte);
        String nur = System.getProperty("blackspire.vorschau.nur"); // z. B. "dashboard,bibliothek": nur diese fotografieren
        if (nur != null) {
            List<String> keep = List.of(nur.split(","));
            todo.removeIf(x -> !keep.contains(x.name()));
        }
        Runnable[] next = new Runnable[1];
        next[0] = () -> {
            if (todo.isEmpty()) { Platform.exit(); System.exit(0); return; }
            Schritt s = todo.remove(0);
            s.oeffnen().run();
            long start = System.currentTimeMillis();
            javafx.animation.Timeline poll = new javafx.animation.Timeline();
            poll.getKeyFrames().add(new javafx.animation.KeyFrame(Duration.millis(250), e -> {
                double t = (System.currentTimeMillis() - start) / 1000.0;
                if (t < s.min()) return;
                boolean ok = s.fertig().getAsBoolean();
                if (!ok && t < s.max()) return;
                poll.stop();
                if (!ok) System.out.println("Vorschau: Zeitlimit bei " + s.name());
                save(stage, new File(dir, s.name() + ".png"), skala);
                next[0].run();
            }));
            poll.setCycleCount(javafx.animation.Animation.INDEFINITE);
            poll.play();
        };
        next[0].run();
    }

    private static void save(Stage stage, File f, double skala) {
        Scene scene = stage.getScene();
        WritableImage img;
        if (skala == 1) {
            img = scene.snapshot(null);
        } else {
            SnapshotParameters p = new SnapshotParameters();
            p.setTransform(Transform.scale(skala, skala));
            p.setViewport(new javafx.geometry.Rectangle2D(0, 0, scene.getWidth() * skala, scene.getHeight() * skala));
            img = scene.getRoot().snapshot(p, null);
        }
        int w = (int) img.getWidth(), h = (int) img.getHeight();
        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader r = img.getPixelReader();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) bi.setRGB(x, y, r.getArgb(x, y));
        // offene Zusatzfenster (Dialoge, Benachrichtigungen) an ihrer Stelle mit ins Bild zeichnen
        if (skala == 1) {
            java.awt.Graphics2D g = bi.createGraphics();
            for (javafx.stage.Window win : javafx.stage.Window.getWindows()) {
                if (win == stage || !win.isShowing() || win.getScene() == null
                        || win instanceof javafx.scene.control.Tooltip) continue;
                SnapshotParameters sp = new SnapshotParameters();
                sp.setFill(javafx.scene.paint.Color.TRANSPARENT);
                WritableImage o = win.getScene().getRoot().snapshot(sp, null);
                int ow = (int) o.getWidth(), oh = (int) o.getHeight();
                BufferedImage ob = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB);
                PixelReader orr = o.getPixelReader();
                for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) ob.setRGB(x, y, orr.getArgb(x, y));
                g.drawImage(ob, (int) (win.getX() + win.getScene().getX() - stage.getX() - scene.getX()),
                        (int) (win.getY() + win.getScene().getY() - stage.getY() - scene.getY()), null);
            }
            g.dispose();
        }
        try {
            ImageIO.write(bi, "png", f);
            System.out.println("Vorschau gespeichert: " + f);
        } catch (Exception e) {
            System.out.println("Vorschau fehlgeschlagen: " + f + " " + e);
        }
    }
}
