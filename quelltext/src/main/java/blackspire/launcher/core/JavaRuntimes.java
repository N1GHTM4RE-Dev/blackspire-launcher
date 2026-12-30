package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Laedt die passende Java-Laufzeit von Mojang (so wie der offizielle Launcher):
 * jre-legacy = Java 8 (alte Versionen), java-runtime-gamma = Java 17 (1.18-1.20.4),
 * java-runtime-delta = Java 21 (ab 1.20.5) usw. Spieler brauchen dadurch kein eigenes Java.
 */
public final class JavaRuntimes {
    public static final String ALL_URL =
            "https://piston-meta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";

    private final LauncherPaths paths;

    public JavaRuntimes(LauncherPaths paths) {
        this.paths = paths;
    }

    /** Stellt die Laufzeit bereit und gibt den Pfad zu java(w) zurueck. */
    public Path ensure(String component, Progress progress) throws IOException {
        Path home = paths.runtimes().resolve(component);
        Path exe = javaExe(home);
        Path marker = home.resolve(".fertig");
        if (Files.isRegularFile(exe) && Files.isRegularFile(marker)) return exe;

        progress.step("Java-Laufzeit laden (" + component + ")");
        JsonObject all = Http.getJson(ALL_URL).getAsJsonObject();
        JsonObject forOs = all.getAsJsonObject(Platform.runtimeKey());
        JsonArray entries = forOs == null ? null : forOs.getAsJsonArray(component);
        if (entries == null || entries.isEmpty()) {
            throw new IOException("Mojang bietet " + component + " für " + Platform.runtimeKey() + " nicht an");
        }
        String manifestUrl = entries.get(0).getAsJsonObject().getAsJsonObject("manifest").get("url").getAsString();
        JsonObject files = Http.getJson(manifestUrl).getAsJsonObject().getAsJsonObject("files");

        DownloadBatch batch = new DownloadBatch();
        for (Map.Entry<String, JsonElement> f : files.entrySet()) {
            JsonObject info = f.getValue().getAsJsonObject();
            Path target = home.resolve(f.getKey());
            switch (info.get("type").getAsString()) {
                case "directory" -> Files.createDirectories(target);
                case "file" -> {
                    JsonObject raw = info.getAsJsonObject("downloads").getAsJsonObject("raw");
                    batch.add(raw.get("url").getAsString(), target, raw.get("sha1").getAsString(), raw.get("size").getAsLong());
                }
                default -> { /* Links gibt es nur unter macOS/Linux; spaeter ergaenzen */ }
            }
        }
        batch.run(progress);
        if (!Platform.OS.equals("windows")) {
            for (Map.Entry<String, JsonElement> f : files.entrySet()) {
                JsonObject info = f.getValue().getAsJsonObject();
                if (info.has("executable") && info.get("executable").getAsBoolean()) {
                    home.resolve(f.getKey()).toFile().setExecutable(true);
                }
            }
        }
        if (!Files.isRegularFile(exe)) throw new IOException("Java nicht gefunden nach Download: " + exe);
        Files.writeString(marker, "ok");
        return exe;
    }

    private static Path javaExe(Path home) {
        // javaw = ohne schwarzes Konsolenfenster; Ausgabe wird trotzdem ueber Pipes gelesen
        return Platform.OS.equals("windows") ? home.resolve("bin/javaw.exe") : home.resolve("bin/java");
    }
}
