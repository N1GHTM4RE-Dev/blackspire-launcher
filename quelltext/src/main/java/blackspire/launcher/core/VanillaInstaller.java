package blackspire.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Laedt alles, was eine Vanilla-Version zum Start braucht:
 * Versions-JSON, Client-JAR, Libraries (+ Natives), Assets, Log-Konfiguration.
 */
public final class VanillaInstaller {
    public static final String RESOURCES_URL = "https://resources.download.minecraft.net/";

    /** Ergebnis der Vorbereitung; daraus baut {@link GameLauncher} den Startbefehl. */
    public record Prepared(String id, JsonObject json, List<Path> classpath, Path nativesDir,
                           String assetIndex, Path gameAssets, String loggingArgument, String javaComponent) {}

    private final LauncherPaths paths;

    public VanillaInstaller(LauncherPaths paths) {
        this.paths = paths;
    }

    public Prepared install(VersionList.Entry entry, Path gameDir, Progress progress) throws IOException {
        String id = entry.id();
        progress.step("Versionsdaten laden (" + id + ")");
        Http.download(entry.url(), paths.versionJson(id), entry.sha1(), -1);
        JsonObject json = JsonParser.parseString(Files.readString(paths.versionJson(id))).getAsJsonObject();

        // Client-JAR
        JsonObject client = json.getAsJsonObject("downloads").getAsJsonObject("client");
        progress.step("Spiel laden");
        Http.download(client.get("url").getAsString(), paths.versionJar(id),
                client.get("sha1").getAsString(), client.get("size").getAsLong());

        // Libraries
        progress.step("Bibliotheken laden");
        List<Path> classpath = new ArrayList<>();
        List<Path> nativeJars = new ArrayList<>();
        DownloadBatch libs = new DownloadBatch();
        for (JsonElement el : json.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (!Platform.rulesAllow(lib.has("rules") ? lib.getAsJsonArray("rules") : null, Map.of())) continue;
            JsonObject downloads = lib.has("downloads") ? lib.getAsJsonObject("downloads") : null;
            if (downloads == null) continue; // sehr alte Sonderfaelle ohne Downloadangabe
            if (downloads.has("artifact")) {
                JsonObject art = downloads.getAsJsonObject("artifact");
                Path p = paths.libraries().resolve(art.get("path").getAsString());
                libs.add(art.get("url").getAsString(), p, art.get("sha1").getAsString(), art.get("size").getAsLong());
                if (!classpath.contains(p)) classpath.add(p);
            }
            // Alte Versionen (bis 1.18): Natives als "classifier", werden in einen Ordner entpackt
            if (lib.has("natives") && lib.getAsJsonObject("natives").has(Platform.OS)) {
                String classifier = lib.getAsJsonObject("natives").get(Platform.OS).getAsString()
                        .replace("${arch}", System.getProperty("os.arch").contains("64") ? "64" : "32");
                JsonObject cls = downloads.has("classifiers") ? downloads.getAsJsonObject("classifiers") : null;
                if (cls != null && cls.has(classifier)) {
                    JsonObject art = cls.getAsJsonObject(classifier);
                    Path p = paths.libraries().resolve(art.get("path").getAsString());
                    libs.add(art.get("url").getAsString(), p, art.get("sha1").getAsString(), art.get("size").getAsLong());
                    nativeJars.add(p);
                }
            }
        }
        libs.run(progress);
        classpath.add(paths.versionJar(id));

        Path natives = paths.natives(id);
        Files.createDirectories(natives);
        for (Path jar : nativeJars) extractNatives(jar, natives);

        // Assets
        String[] assetInfo = installAssets(json, gameDir, progress);

        // Log-Konfiguration (enthaelt u. a. die Log4Shell-Absicherung)
        String loggingArg = null;
        if (json.has("logging") && json.getAsJsonObject("logging").has("client")) {
            JsonObject lc = json.getAsJsonObject("logging").getAsJsonObject("client");
            JsonObject file = lc.getAsJsonObject("file");
            Path cfg = paths.assets().resolve("log_configs").resolve(file.get("id").getAsString());
            Http.download(file.get("url").getAsString(), cfg, file.get("sha1").getAsString(), file.get("size").getAsLong());
            loggingArg = lc.get("argument").getAsString().replace("${path}", cfg.toString());
        }

        String component = json.has("javaVersion")
                ? json.getAsJsonObject("javaVersion").get("component").getAsString() : "jre-legacy";
        return new Prepared(id, json, classpath, natives, assetInfo[0], Path.of(assetInfo[1]), loggingArg, component);
    }

    /** @return {Index-Name, Ordner fuer ${game_assets}} */
    private String[] installAssets(JsonObject json, Path gameDir, Progress progress) throws IOException {
        JsonObject ai = json.getAsJsonObject("assetIndex");
        String indexId = ai.get("id").getAsString();
        Path indexFile = paths.assets().resolve("indexes").resolve(indexId + ".json");
        progress.step("Assets prüfen (" + indexId + ")");
        Http.download(ai.get("url").getAsString(), indexFile, ai.get("sha1").getAsString(), ai.get("size").getAsLong());
        JsonObject index = JsonParser.parseString(Files.readString(indexFile)).getAsJsonObject();
        boolean virtual = index.has("virtual") && index.get("virtual").getAsBoolean();
        boolean mapToResources = index.has("map_to_resources") && index.get("map_to_resources").getAsBoolean();

        DownloadBatch batch = new DownloadBatch();
        JsonObject objects = index.getAsJsonObject("objects");
        for (Map.Entry<String, JsonElement> e : objects.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            String hash = o.get("hash").getAsString();
            String sub = hash.substring(0, 2) + "/" + hash;
            batch.add(RESOURCES_URL + sub, paths.assets().resolve("objects").resolve(sub), hash, o.get("size").getAsLong());
        }
        progress.step("Assets laden (" + batch.size() + " Dateien)");
        batch.run(progress);

        // Sehr alte Versionen erwarten die Assets unter echten Dateinamen
        Path gameAssets = paths.assets();
        if (virtual || mapToResources) {
            gameAssets = mapToResources ? gameDir.resolve("resources") : paths.assets().resolve("virtual").resolve(indexId);
            for (Map.Entry<String, JsonElement> e : objects.entrySet()) {
                String hash = e.getValue().getAsJsonObject().get("hash").getAsString();
                Path src = paths.assets().resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
                Path dst = gameAssets.resolve(e.getKey());
                if (!Files.exists(dst)) {
                    Files.createDirectories(dst.getParent());
                    Files.copy(src, dst);
                }
            }
        }
        return new String[]{indexId, gameAssets.toString()};
    }

    private static void extractNatives(Path jar, Path targetDir) throws IOException {
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(jar))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory() || e.getName().startsWith("META-INF/")) continue;
                Path out = targetDir.resolve(e.getName()).normalize();
                if (!out.startsWith(targetDir)) continue; // Schutz gegen "../" in Archiven
                Files.createDirectories(out.getParent());
                copy(zin, out);
            }
        }
    }

    private static void copy(InputStream in, Path out) throws IOException {
        Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
    }
}
