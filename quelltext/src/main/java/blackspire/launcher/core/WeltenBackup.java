package blackspire.launcher.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Welten-Backup (seit 0.15.0, Doku docs/LAUNCHER.md "Welten-Backup").
 * Packt alle Welten einer Instanz (saves/<welt>/ mit level.dat) in ein ZIP unter
 * <Launcher-Ordner>/backups/<instanz>/<instanz>_JJJJ-MM-TT_HH-mm-ss.zip. Wiederherstellen = ZIP in den Spielordner entpacken.
 * Je Instanz bleiben die neuesten {@link #BEHALTEN} Backups, aeltere loescht der Launcher (nur seine eigenen ZIPs).
 * Nicht waehrend das Spiel laeuft (Minecraft schreibt dann in die Welt).
 */
public final class WeltenBackup {
    public static final int BEHALTEN = 10;
    private static final DateTimeFormatter STEMPEL = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private WeltenBackup() {}

    /** Ordner unter saves/ mit level.dat. */
    public static List<Path> welten(Path gameDir) {
        Path saves = gameDir.resolve("saves");
        if (!Files.isDirectory(saves)) return List.of();
        try (Stream<Path> s = Files.list(saves)) {
            return s.filter(p -> Files.isRegularFile(p.resolve("level.dat"))).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public static Path ordner(LauncherPaths paths, String instanz) {
        return paths.root.resolve("backups").resolve(instanz);
    }

    /** Vorhandene Backups einer Instanz, neueste zuerst. */
    public static List<Path> backups(LauncherPaths paths, String instanz) {
        Path dir = ordner(paths, instanz);
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().startsWith(instanz + "_") && p.getFileName().toString().endsWith(".zip"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** Sichert alle Welten; null, wenn es keine gibt. */
    public static Path sichern(LauncherPaths paths, String instanz, Path gameDir, Progress progress) throws IOException {
        List<Path> welten = welten(gameDir);
        if (welten.isEmpty()) return null;
        List<Path> dateien = new ArrayList<>();
        for (Path w : welten) {
            try (Stream<Path> s = Files.walk(w)) {
                s.filter(Files::isRegularFile).filter(p -> !p.getFileName().toString().equals("session.lock")).forEach(dateien::add);
            }
        }
        long gesamt = 0;
        for (Path f : dateien) gesamt += Files.size(f);
        Path dir = Files.createDirectories(ordner(paths, instanz));
        Path ziel = dir.resolve(instanz + "_" + LocalDateTime.now().format(STEMPEL) + ".zip");
        Path teil = dir.resolve(ziel.getFileName() + ".teil");
        progress.step("Sichere " + welten.size() + (welten.size() == 1 ? " Welt" : " Welten") + " ...");
        long fertig = 0;
        try (OutputStream os = Files.newOutputStream(teil); ZipOutputStream zip = new ZipOutputStream(os)) {
            byte[] buf = new byte[1 << 16];
            for (Path f : dateien) {
                String name = gameDir.relativize(f).toString().replace('\\', '/');
                zip.putNextEntry(new ZipEntry(name));
                try (var in = Files.newInputStream(f)) {
                    for (int n; (n = in.read(buf)) > 0; ) {
                        zip.write(buf, 0, n);
                        fertig += n;
                        progress.progress(fertig, gesamt);
                    }
                }
                zip.closeEntry();
            }
        } catch (IOException e) {
            Files.deleteIfExists(teil);
            throw e;
        }
        Files.move(teil, ziel);
        aufraeumen(paths, instanz);
        progress.log("Backup gespeichert: " + ziel);
        return ziel;
    }

    /** Behaelt die neuesten BEHALTEN Backups. */
    static void aufraeumen(LauncherPaths paths, String instanz) {
        List<Path> alle = backups(paths, instanz);
        for (int i = BEHALTEN; i < alle.size(); i++) {
            try {
                Files.deleteIfExists(alle.get(i));
            } catch (IOException ignored) {
                // naechstes Mal
            }
        }
    }
}
