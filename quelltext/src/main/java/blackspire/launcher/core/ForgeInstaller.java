package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installiert Forge (neues Installer-Format ab 1.13, getestet mit 1.20.1) wie der offizielle Forge-Installer:
 * Installer laden, Libraries laden, "Processors" ausfuehren (Minecraft-JAR zerlegen, umbenennen, patchen),
 * danach die Forge-Versionsdatei mit der Vanilla-Version zusammenfuehren.
 *
 * Hinweis: Forge finanziert sich ueber Werbung auf der Download-Seite und bittet im Installer,
 * die Installation nicht zu automatisieren bzw. das Projekt sonst zu unterstuetzen (siehe docs/LAUNCHER.md).
 */
public final class ForgeInstaller {
    public static final String MAVEN = "https://maven.minecraftforge.net/";
    /** NeoForge nutzt dasselbe Installer-Format (seit 0.10.0). */
    public static final String NEO_MAVEN = "https://maven.neoforged.net/releases/";

    private final LauncherPaths paths;

    public ForgeInstaller(LauncherPaths paths) {
        this.paths = paths;
    }

    /** z. B. mcVersion "1.20.1", forgeVersion "47.4.28" -> Versions-ID "1.20.1-forge-47.4.28". */
    public VanillaInstaller.Prepared install(VersionList.Entry vanillaEntry, String forgeVersion, Path gameDir,
                                             Progress progress) throws IOException {
        String full = vanillaEntry.id() + "-" + forgeVersion;
        return install(vanillaEntry, "Forge " + forgeVersion, MAVEN,
                "net/minecraftforge/forge/" + full + "/forge-" + full + "-installer.jar", gameDir, progress);
    }

    /**
     * NeoForge, z. B. "21.1.77" (Minecraft 1.21.1). Fuer Minecraft 1.20.1 hiess NeoForge noch
     * net.neoforged:forge mit Versionen wie "47.1.106".
     */
    public VanillaInstaller.Prepared installNeo(VersionList.Entry vanillaEntry, String neoVersion, Path gameDir,
                                                Progress progress) throws IOException {
        String mc = vanillaEntry.id();
        String instPath = mc.equals("1.20.1")
                ? "net/neoforged/forge/" + mc + "-" + neoVersion + "/forge-" + mc + "-" + neoVersion + "-installer.jar"
                : "net/neoforged/neoforge/" + neoVersion + "/neoforge-" + neoVersion + "-installer.jar";
        return install(vanillaEntry, "NeoForge " + neoVersion, NEO_MAVEN, instPath, gameDir, progress);
    }

    private VanillaInstaller.Prepared install(VersionList.Entry vanillaEntry, String label, String maven, String instPath,
                                              Path gameDir, Progress progress) throws IOException {
        String mc = vanillaEntry.id();
        VanillaInstaller.Prepared vanilla = new VanillaInstaller(paths).install(vanillaEntry, gameDir, progress);
        Path java = new JavaRuntimes(paths).ensure(vanilla.javaComponent(), progress);

        progress.step(label + " laden");
        Path installer = paths.libraries().resolve(instPath);
        String instSha = Http.getString(maven + instPath + ".sha1").trim();
        Http.download(maven + instPath, installer, instSha, -1);

        JsonObject profile;
        JsonObject forgeJson;
        try (ZipFile zip = new ZipFile(installer.toFile())) {
            profile = readJson(zip, "install_profile.json");
            forgeJson = readJson(zip, profile.get("json").getAsString().substring(1));
            // Mitgelieferte Forge-JARs (universal, fmlloader ...) in den Libraries-Ordner
            for (ZipEntry e : Collections.list(zip.entries())) {
                if (e.isDirectory() || !e.getName().startsWith("maven/")) continue;
                Path out = paths.libraries().resolve(e.getName().substring("maven/".length())).normalize();
                if (!out.startsWith(paths.libraries())) continue;
                Files.createDirectories(out.getParent());
                try (InputStream in = zip.getInputStream(e)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
            }
        }
        String id = forgeJson.get("id").getAsString();

        progress.step("Forge-Bibliotheken laden");
        DownloadBatch batch = new DownloadBatch();
        addLibraries(profile.getAsJsonArray("libraries"), batch, maven);
        addLibraries(forgeJson.getAsJsonArray("libraries"), batch, maven);
        batch.run(progress);

        Path marker = paths.versionDir(id).resolve(".forge-fertig");
        if (!Files.isRegularFile(marker)) {
            runProcessors(profile, installer, vanilla, java, progress);
        }

        // Versionsdatei + Spiel-JAR unter der Forge-ID ablegen (wie der offizielle Launcher)
        Files.createDirectories(paths.versionDir(id));
        Files.writeString(paths.versionJson(id), forgeJson.toString());
        Files.copy(paths.versionJar(mc), paths.versionJar(id), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(marker, "ok");

        return merge(id, forgeJson, vanilla);
    }

    // ---------------------------------------------------------------- Processors

    private void runProcessors(JsonObject profile, Path installer, VanillaInstaller.Prepared vanilla, Path java,
                               Progress progress) throws IOException {
        Path temp = paths.root.resolve("temp").resolve("forge-" + System.nanoTime());
        Map<String, String> data = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : profile.getAsJsonObject("data").entrySet()) {
            String v = e.getValue().getAsJsonObject().get("client").getAsString();
            if (v.startsWith("/")) { // Datei aus dem Installer
                Path out = temp.resolve(v.substring(1));
                try (ZipFile zip = new ZipFile(installer.toFile())) {
                    ZipEntry ze = zip.getEntry(v.substring(1));
                    Files.createDirectories(out.getParent());
                    try (InputStream in = zip.getInputStream(ze)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
                }
                v = out.toString();
            }
            data.put(e.getKey(), v);
        }
        data.put("SIDE", "client");
        data.put("MINECRAFT_JAR", paths.versionJar(vanilla.id()).toString());
        data.put("MINECRAFT_VERSION", vanilla.id());
        data.put("ROOT", paths.root.toString());
        data.put("INSTALLER", installer.toString());
        data.put("LIBRARY_DIR", paths.libraries().toString());

        JsonArray procs = profile.getAsJsonArray("processors");
        int n = 0;
        for (JsonElement el : procs) {
            n++;
            JsonObject p = el.getAsJsonObject();
            if (p.has("sides")) {
                boolean client = false;
                for (JsonElement s : p.getAsJsonArray("sides")) client |= s.getAsString().equals("client");
                if (!client) continue;
            }
            Map<String, String> outputs = new HashMap<>();
            if (p.has("outputs")) {
                for (Map.Entry<String, JsonElement> o : p.getAsJsonObject("outputs").entrySet()) {
                    outputs.put(resolve(o.getKey(), data), stripQuotes(resolve(o.getValue().getAsString(), data)));
                }
            }
            if (!outputs.isEmpty() && outputsValid(outputs)) continue;

            Path jar = paths.libraries().resolve(mavenPath(p.get("jar").getAsString()));
            List<String> cp = new ArrayList<>();
            cp.add(jar.toString());
            for (JsonElement c : p.getAsJsonArray("classpath")) cp.add(paths.libraries().resolve(mavenPath(c.getAsString())).toString());
            String mainClass;
            try (JarFile jf = new JarFile(jar.toFile())) {
                mainClass = jf.getManifest().getMainAttributes().getValue("Main-Class");
            }
            List<String> cmd = new ArrayList<>();
            cmd.add(consoleJava(java).toString());
            cmd.add("-cp");
            cmd.add(String.join(Platform.CLASSPATH_SEPARATOR, cp));
            cmd.add(mainClass);
            for (JsonElement a : p.getAsJsonArray("args")) cmd.add(stripQuotes(resolve(a.getAsString(), data)));

            String name = p.get("jar").getAsString().split(":")[1];
            progress.step("Forge einrichten (" + n + "/" + procs.size() + ": " + name + ")");
            runAndWait(cmd, progress);
            if (!outputs.isEmpty() && !outputsValid(outputs)) {
                throw new IOException("Forge-Schritt " + name + " hat ein falsches Ergebnis erzeugt");
            }
        }
        deleteTree(temp);
    }

    private static void runAndWait(List<String> cmd, Progress progress) throws IOException {
        Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) progress.log("  [forge] " + line);
        }
        try {
            int code = proc.waitFor();
            if (code != 0) throw new IOException("Forge-Schritt fehlgeschlagen (Code " + code + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Abgebrochen", e);
        }
    }

    private static boolean outputsValid(Map<String, String> outputs) throws IOException {
        for (Map.Entry<String, String> o : outputs.entrySet()) {
            Path f = Path.of(o.getKey());
            if (!Files.isRegularFile(f) || !o.getValue().equalsIgnoreCase(Http.sha1(f))) return false;
        }
        return true;
    }

    /** {KEY} -> Datenwert, [maven:coords] -> Pfad im Libraries-Ordner, sonst unveraendert. */
    private String resolve(String s, Map<String, String> data) {
        if (s.startsWith("{") && s.endsWith("}")) {
            String v = data.get(s.substring(1, s.length() - 1));
            if (v == null) throw new IllegalStateException("Unbekannter Forge-Wert " + s);
            return resolve(v, data);
        }
        if (s.startsWith("[") && s.endsWith("]")) {
            return paths.libraries().resolve(mavenPath(s.substring(1, s.length() - 1))).toString();
        }
        // Platzhalter mitten im Text (z. B. "{ROOT}/libraries/")
        for (Map.Entry<String, String> e : data.entrySet()) {
            if (s.contains("{" + e.getKey() + "}")) s = s.replace("{" + e.getKey() + "}", e.getValue());
        }
        return s;
    }

    private static String stripQuotes(String s) {
        return s.length() >= 2 && s.startsWith("'") && s.endsWith("'") ? s.substring(1, s.length() - 1) : s;
    }

    /** group:artifact:version[:classifier][@ext] -> group/pfad/artifact/version/artifact-version[-classifier].ext */
    public static String mavenPath(String coords) {
        String ext = "jar";
        int at = coords.indexOf('@');
        if (at >= 0) { ext = coords.substring(at + 1); coords = coords.substring(0, at); }
        String[] p = coords.split(":");
        String file = p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + "." + ext;
        return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + file;
    }

    // ---------------------------------------------------------------- Libraries + Zusammenfuehren

    private void addLibraries(JsonArray libs, DownloadBatch batch, String maven) {
        if (libs == null) return;
        for (JsonElement el : libs) {
            JsonObject lib = el.getAsJsonObject();
            if (!Platform.rulesAllow(lib.has("rules") ? lib.getAsJsonArray("rules") : null, Map.of())) continue;
            JsonObject art = lib.has("downloads") ? lib.getAsJsonObject("downloads").getAsJsonObject("artifact") : null;
            if (art == null) {
                String path = mavenPath(lib.get("name").getAsString());
                String base = lib.has("url") ? lib.get("url").getAsString() : maven;
                batch.add(base + path, paths.libraries().resolve(path), null, -1);
                continue;
            }
            String url = art.get("url").getAsString();
            if (url.isEmpty()) continue; // kommt aus dem Installer oder entsteht durch die Processors
            batch.add(url, paths.libraries().resolve(art.get("path").getAsString()),
                    art.get("sha1").getAsString(), art.get("size").getAsLong());
        }
    }

    private VanillaInstaller.Prepared merge(String id, JsonObject forgeJson, VanillaInstaller.Prepared vanilla) {
        JsonObject merged = vanilla.json().deepCopy();
        merged.addProperty("id", id);
        merged.add("mainClass", forgeJson.get("mainClass"));
        if (forgeJson.has("arguments")) {
            JsonObject args = merged.has("arguments") ? merged.getAsJsonObject("arguments") : new JsonObject();
            for (String kind : new String[]{"jvm", "game"}) {
                JsonArray target = args.has(kind) ? args.getAsJsonArray(kind) : new JsonArray();
                JsonObject fa = forgeJson.getAsJsonObject("arguments");
                if (fa.has(kind)) target.addAll(fa.getAsJsonArray(kind));
                args.add(kind, target);
            }
            merged.add("arguments", args);
        }
        // Classpath: erst Forge, dann Vanilla-Libraries, zuletzt die Spiel-JAR unter Forge-ID
        Set<Path> cp = new LinkedHashSet<>();
        for (JsonElement el : forgeJson.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            String path = lib.has("downloads") ? lib.getAsJsonObject("downloads").getAsJsonObject("artifact").get("path").getAsString()
                    : mavenPath(lib.get("name").getAsString());
            cp.add(paths.libraries().resolve(path));
        }
        Path vanillaJar = paths.versionJar(vanilla.id());
        for (Path p : vanilla.classpath()) if (!p.equals(vanillaJar)) cp.add(p);
        cp.add(paths.versionJar(id));
        return new VanillaInstaller.Prepared(id, merged, new ArrayList<>(cp), vanilla.nativesDir(), vanilla.assetIndex(),
                vanilla.gameAssets(), vanilla.loggingArgument(), vanilla.javaComponent());
    }

    private static JsonObject readJson(ZipFile zip, String name) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null) throw new IOException("Im Forge-Installer fehlt " + name);
        try (InputStream in = zip.getInputStream(e)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Path consoleJava(Path java) {
        Path c = java.resolveSibling("java.exe");
        return Files.isRegularFile(c) ? c : java;
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir)) return;
        try (var s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) { }
    }
}
