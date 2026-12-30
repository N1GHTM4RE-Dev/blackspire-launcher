package blackspire.launcher.core;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Modrinth-Modpacks (.mrpack, seit 0.9.0, Doku: docs/LAUNCHER.md "Modpacks"). Jedes Modpack bekommt eine
 * eigene Instanz "modpack-<slug>" mit modpack.json (Version, Loader, Liste der gelegten Dateien).
 * Unterstuetzte Loader: Forge, NeoForge (seit 0.10.0) und Fabric.
 */
public final class Modpacks {
    private static final String MODRINTH = "https://api.modrinth.com/v2/";
    public static final String PREFIX = "modpack-";
    private static final String STATE = "modpack.json";
    /** Erlaubte Download-Hosts laut .mrpack-Format (Modrinth-Doku). */
    private static final Set<String> HOSTS = Set.of("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com");

    /** Ein installiertes Modpack. loader: "forge" oder "fabric". */
    public record Modpack(String instance, String slug, String title, String version, String mc, String loader,
                          String loaderVersion, String iconUrl) {
        public String loaderName() {
            return switch (loader) { case "fabric" -> "Fabric"; case "neoforge" -> "NeoForge"; default -> "Forge"; };
        }
    }

    private Modpacks() {}

    /** Installiert (oder aktualisiert) die neueste passende Version des Modpacks slug. */
    public static Modpack install(LauncherPaths paths, String slug, Progress progress) throws IOException {
        JsonObject project = Http.getJson(MODRINTH + "project/" + slug).getAsJsonObject();
        slug = project.get("slug").getAsString();
        progress.step("Modpack " + project.get("title").getAsString() + ": Version suchen");
        // Schon installiert? Dann nur Versionen mit derselben Minecraft-Version und demselben Loader
        // (sonst wuerde ein "Update" z. B. von Forge 1.20.1 auf NeoForge 1.21.1 springen und Welten gefaehrden)
        Modpack installed = readState(paths.instance(PREFIX + slug)).modpack;
        JsonObject v = installed == null ? pickVersion(slug, null, null) : pickVersion(slug, installed.mc(), installed.loader());
        if (v == null) throw new IOException(installed == null ? "Dieses Modpack gibt es nicht für Forge, NeoForge oder Fabric."
                : "Keine Version für " + installed.loaderName() + " " + installed.mc() + " mehr gefunden.");
        JsonObject file = null;
        for (JsonElement f : v.getAsJsonArray("files")) {
            JsonObject fo = f.getAsJsonObject();
            if (fo.get("filename").getAsString().endsWith(".mrpack") && (file == null || fo.get("primary").getAsBoolean())) file = fo;
        }
        if (file == null) throw new IOException("Keine .mrpack-Datei in Version " + v.get("version_number").getAsString());

        Path mrpack = paths.root.resolve("temp").resolve(slug + "-" + v.get("id").getAsString() + ".mrpack");
        progress.step("Modpack laden (" + v.get("version_number").getAsString() + ")");
        Http.download(file.get("url").getAsString(), mrpack, file.getAsJsonObject("hashes").get("sha1").getAsString(),
                file.get("size").getAsLong());

        String instance = PREFIX + slug;
        Path gameDir = paths.instance(instance);
        Files.createDirectories(gameDir);
        Set<String> oldFiles = new LinkedHashSet<>(readState(gameDir).files);
        Set<String> newFiles = new LinkedHashSet<>();
        String mc, loader, loaderVersion;
        try (ZipFile zip = new ZipFile(mrpack.toFile())) {
            ZipEntry ie = zip.getEntry("modrinth.index.json");
            if (ie == null) throw new IOException("Keine gültige .mrpack-Datei (modrinth.index.json fehlt).");
            JsonObject index;
            try (InputStream in = zip.getInputStream(ie)) {
                index = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
            JsonObject deps = index.getAsJsonObject("dependencies");
            mc = deps.get("minecraft").getAsString();
            if (deps.has("forge")) { loader = "forge"; loaderVersion = deps.get("forge").getAsString(); }
            else if (deps.has("neoforge")) { loader = "neoforge"; loaderVersion = deps.get("neoforge").getAsString(); }
            else if (deps.has("fabric-loader")) { loader = "fabric"; loaderVersion = deps.get("fabric-loader").getAsString(); }
            else throw new IOException("Loader " + deps.keySet() + " wird noch nicht unterstützt (Forge, NeoForge und Fabric).");

            progress.step("Mods des Modpacks laden");
            DownloadBatch batch = new DownloadBatch();
            for (JsonElement el : index.getAsJsonArray("files")) {
                JsonObject f = el.getAsJsonObject();
                if (f.has("env") && "unsupported".equals(f.getAsJsonObject("env").get("client").getAsString())) continue;
                String rel = f.get("path").getAsString();
                Path target = safe(gameDir, rel);
                String url = null;
                for (JsonElement d : f.getAsJsonArray("downloads")) {
                    String u = d.getAsString();
                    if (HOSTS.contains(URI.create(u).getHost())) { url = u; break; }
                }
                if (url == null) throw new IOException("Download-Adresse nicht erlaubt: " + rel);
                batch.add(url, target, f.getAsJsonObject("hashes").get("sha1").getAsString(),
                        f.has("fileSize") ? f.get("fileSize").getAsLong() : -1);
                newFiles.add(rel.replace('\\', '/'));
            }
            batch.run(progress);

            // Dateien der alten Version entfernen, die es in der neuen nicht mehr gibt (eigene Dateien bleiben)
            for (String old : oldFiles) if (!newFiles.contains(old)) Files.deleteIfExists(safe(gameDir, old));

            progress.step("Einstellungen des Modpacks übernehmen");
            for (String prefix : new String[]{"overrides/", "client-overrides/"}) {
                for (ZipEntry e : Collections.list(zip.entries())) {
                    if (e.isDirectory() || !e.getName().startsWith(prefix)) continue;
                    Path out = safe(gameDir, e.getName().substring(prefix.length()));
                    Files.createDirectories(out.getParent());
                    try (InputStream in = zip.getInputStream(e)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
                }
            }
        }
        Files.deleteIfExists(mrpack);
        Modpack m = new Modpack(instance, slug, project.get("title").getAsString(), v.get("version_number").getAsString(),
                mc, loader, loaderVersion, project.has("icon_url") && !project.get("icon_url").isJsonNull()
                ? project.get("icon_url").getAsString() : "");
        writeState(gameDir, m, newFiles);
        progress.log("Modpack " + m.title() + " " + m.version() + " installiert (" + m.loaderName() + " " + mc + ", "
                + newFiles.size() + " Dateien).");
        return m;
    }

    /** Alle installierten Modpacks, nach Name. */
    /**
     * Neueste unterstuetzte Version (Release bevorzugt), oder null. mc/loader (z. B. "1.20.1", "forge")
     * schraenken auf diese Minecraft-Version und diesen Loader ein; null = beliebig.
     */
    private static JsonObject pickVersion(String slug, String mc, String loader) throws IOException {
        JsonArray versions = Http.getJson(MODRINTH + "project/" + slug + "/version").getAsJsonArray();
        JsonObject v = null;
        for (JsonElement e : versions) { // Liste ist neueste zuerst; Release bevorzugen
            JsonObject o = e.getAsJsonObject();
            if (!supported(o.getAsJsonArray("loaders"))) continue;
            if (mc != null && !contains(o.getAsJsonArray("game_versions"), mc)) continue;
            if (loader != null && !contains(o.getAsJsonArray("loaders"), loader)) continue;
            if (v == null) v = o;
            if ("release".equals(o.get("version_type").getAsString())) { v = o; break; }
        }
        return v;
    }

    /** Versionsnummer, die install() heute laden wuerde, wenn sie sich von der installierten unterscheidet; sonst null. */
    public static String newerVersion(Modpack m) throws IOException {
        JsonObject v = pickVersion(m.slug(), m.mc(), m.loader());
        if (v == null) return null;
        String latest = v.get("version_number").getAsString();
        return latest.equals(m.version()) ? null : latest;
    }

    public static List<Modpack> list(LauncherPaths paths) {
        List<Modpack> out = new ArrayList<>();
        Path dir = paths.root.resolve("instances");
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!p.getFileName().toString().startsWith(PREFIX)) continue;
                State st = readState(p);
                if (st.modpack != null) out.add(st.modpack);
            }
        } catch (IOException ignored) {
            // leer zurueckgeben
        }
        out.sort(Comparator.comparing(m -> m.title().toLowerCase()));
        return out;
    }

    /** Loescht die ganze Instanz des Modpacks (Welten, Einstellungen, Mods). */
    public static void remove(LauncherPaths paths, Modpack m) throws IOException {
        if (!m.instance().startsWith(PREFIX)) throw new IOException("Keine Modpack-Instanz: " + m.instance());
        Path dir = paths.instance(m.instance());
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) Files.delete(p);
        }
    }

    private static boolean contains(JsonArray arr, String value) {
        if (arr == null) return false;
        for (JsonElement e : arr) if (value.equals(e.getAsString())) return true;
        return false;
    }

    private static boolean supported(JsonArray loaders) {
        for (JsonElement l : loaders) {
            String s = l.getAsString();
            if (s.equals("forge") || s.equals("neoforge") || s.equals("fabric")) return true;
        }
        return false;
    }

    /** Pfad aus dem Modpack in der Instanz aufloesen; nichts ausserhalb erlauben. */
    private static Path safe(Path gameDir, String rel) throws IOException {
        Path base = gameDir.toAbsolutePath().normalize();
        Path p = base.resolve(rel.replace('\\', '/')).normalize();
        if (!p.startsWith(base) || p.equals(base)) throw new IOException("Ungültiger Pfad im Modpack: " + rel);
        return p;
    }

    private record State(Modpack modpack, List<String> files) {}

    private static State readState(Path gameDir) {
        Path f = gameDir.resolve(STATE);
        if (!Files.isRegularFile(f)) return new State(null, List.of());
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            List<String> files = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("files")) files.add(e.getAsString());
            Modpack m = new Modpack(gameDir.getFileName().toString(), o.get("slug").getAsString(), o.get("title").getAsString(),
                    o.get("version").getAsString(), o.get("mc").getAsString(), o.get("loader").getAsString(),
                    o.get("loaderVersion").getAsString(), o.has("icon") ? o.get("icon").getAsString() : "");
            return new State(m, files);
        } catch (Exception e) {
            return new State(null, List.of());
        }
    }

    private static void writeState(Path gameDir, Modpack m, Set<String> files) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("slug", m.slug());
        o.addProperty("title", m.title());
        o.addProperty("version", m.version());
        o.addProperty("mc", m.mc());
        o.addProperty("loader", m.loader());
        o.addProperty("loaderVersion", m.loaderVersion());
        o.addProperty("icon", m.iconUrl());
        JsonArray arr = new JsonArray();
        files.forEach(arr::add);
        o.add("files", arr);
        Files.writeString(gameDir.resolve(STATE), new GsonBuilder().setPrettyPrinting().create().toJson(o));
    }
}
