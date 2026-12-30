package blackspire.launcher.core;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Baut aus der Quell-Liste (Blackspire_Launcher/pakete/quelle.json) die Paketliste pakete.json:
 * - "local": eigene JAR (Pfad relativ zur Quell-Liste, "*" im Dateinamen = neueste passende Datei),
 *   URL = urlBase + Dateiname, oder file:-Adresse solange kein urlBase gesetzt ist (lokaler Test).
 * - "modrinth": Projekt-Slug; nimmt die neueste Forge-Version fuer die Minecraft-Version des Pakets und
 *   fuegt Pflicht-Abhaengigkeiten automatisch als versteckte Mods hinzu. Die Dateien kommen direkt von Modrinth.
 */
public final class ManifestBuilder {
    private static final String MODRINTH = "https://api.modrinth.com/v2/";

    private ManifestBuilder() {}

    public static void build(Path source, Path out, Progress progress) throws IOException {
        build(source, out, null, null, null, progress);
    }

    /**
     * urlBaseOverride/versionOverride (wenn nicht null) ersetzen urlBase bzw. "version" aus der Quelle;
     * copyTo (wenn nicht null) bekommt eine Kopie jeder eigenen Mod (fuer tools/veroeffentlichen.ps1).
     */
    public static void build(Path source, Path out, String urlBaseOverride, String versionOverride, Path copyTo,
                             Progress progress) throws IOException {
        JsonObject src = JsonParser.parseString(Files.readString(source)).getAsJsonObject();
        Path base = source.toAbsolutePath().getParent();
        String urlBase = urlBaseOverride != null ? urlBaseOverride : src.has("urlBase") ? src.get("urlBase").getAsString() : "";
        List<Pack> packs = new ArrayList<>();
        for (JsonElement pe : src.getAsJsonArray("packs")) {
            JsonObject p = pe.getAsJsonObject();
            String mc = p.get("mc").getAsString();
            Map<String, Pack.Mod> mods = new LinkedHashMap<>();
            for (JsonElement me : p.getAsJsonArray("mods")) {
                JsonObject m = me.getAsJsonObject();
                boolean optional = m.has("optional") && m.get("optional").getAsBoolean();
                boolean def = m.has("default") && m.get("default").getAsBoolean();
                String desc = m.has("description") ? m.get("description").getAsString() : "";
                if (m.has("local")) {
                    Path jar = findLocal(base, m.get("local").getAsString());
                    String file = jar.getFileName().toString();
                    String url = urlBase.isEmpty() ? jar.toUri().toString() : urlBase + file;
                    progress.log("eigene Mod: " + file);
                    if (copyTo != null) {
                        Files.createDirectories(copyTo);
                        Files.copy(jar, copyTo.resolve(file), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    mods.put(m.get("id").getAsString(), new Pack.Mod(m.get("id").getAsString(), m.get("name").getAsString(),
                            desc, file, url, Http.sha1(jar), Files.size(jar), optional, def, false, List.of()));
                } else if (m.has("modrinth")) {
                    addModrinth(m.get("modrinth").getAsString(), m.has("name") ? m.get("name").getAsString() : null,
                            desc, mc, optional, def, false, mods, progress);
                }
            }
            String version = versionOverride != null ? versionOverride : p.has("version") ? p.get("version").getAsString() : LocalDate.now().toString();
            packs.add(new Pack(p.get("id").getAsString(), p.get("title").getAsString(), mc,
                    p.get("forge").getAsString(), version, new ArrayList<>(mods.values())));
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.writeString(out, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                .toJson(PackManifest.toJson(packs)));
        progress.log("Paketliste geschrieben: " + out.toAbsolutePath());
    }

    /** Laedt eine Mod von Modrinth (und rekursiv ihre Pflicht-Abhaengigkeiten). Gibt die ID (Slug) zurueck. */
    /** Neueste Forge-Version eines Modrinth-Projekts fuer diese Minecraft-Version (Release bevorzugt). */
    static JsonObject pickForgeVersion(String slug, String mc) throws IOException {
        String q = "?loaders=" + enc("[\"forge\"]") + "&game_versions=" + enc("[\"" + mc + "\"]");
        JsonArray versions = Http.getJson(MODRINTH + "project/" + slug + "/version" + q).getAsJsonArray();
        if (versions.isEmpty()) throw new IOException("Modrinth: keine Forge-" + mc + "-Version von " + slug);
        JsonObject v = versions.get(0).getAsJsonObject();
        for (JsonElement e : versions) {
            if ("release".equals(e.getAsJsonObject().get("version_type").getAsString())) { v = e.getAsJsonObject(); break; }
        }
        return v;
    }

    static JsonObject primaryFile(JsonObject version) {
        JsonObject file = null;
        for (JsonElement f : version.getAsJsonArray("files")) {
            if (file == null || f.getAsJsonObject().get("primary").getAsBoolean()) file = f.getAsJsonObject();
        }
        return file;
    }

    static String addModrinth(String slugOrId, String name, String desc, String mc, boolean optional, boolean def,
                                      boolean hidden, Map<String, Pack.Mod> mods, Progress progress) throws IOException {
        JsonObject project = Http.getJson(MODRINTH + "project/" + slugOrId).getAsJsonObject();
        String slug = project.get("slug").getAsString();
        if (mods.containsKey(slug)) return slug;
        JsonObject v = pickForgeVersion(slug, mc);
        JsonObject file = primaryFile(v);
        // Platz reservieren (gegen Kreise), dann Abhaengigkeiten aufloesen
        mods.put(slug, null);
        List<String> requires = new ArrayList<>();
        for (JsonElement d : v.getAsJsonArray("dependencies")) {
            JsonObject dep = d.getAsJsonObject();
            if (!"required".equals(dep.get("dependency_type").getAsString()) || dep.get("project_id").isJsonNull()) continue;
            String depId = dep.get("project_id").getAsString();
            String existing = findBySlugOrProject(mods, depId);
            requires.add(existing != null ? existing
                    : addModrinth(depId, null, "", mc, true, false, true, mods, progress));
        }
        String title = name != null ? name : project.get("title").getAsString();
        String description = desc.isEmpty() && !hidden ? project.get("description").getAsString() : desc;
        progress.log("Modrinth: " + slug + " " + v.get("version_number").getAsString()
                + (requires.isEmpty() ? "" : " (braucht " + String.join(", ", requires) + ")"));
        mods.put(slug, new Pack.Mod(slug, title, description, file.get("filename").getAsString(),
                file.get("url").getAsString(), file.getAsJsonObject("hashes").get("sha1").getAsString(),
                file.get("size").getAsLong(), optional, def, hidden, requires));
        PROJECT_IDS.put(project.get("id").getAsString(), slug);
        return slug;
    }

    private static final Map<String, String> PROJECT_IDS = new LinkedHashMap<>();

    private static String findBySlugOrProject(Map<String, Pack.Mod> mods, String projectId) {
        String slug = PROJECT_IDS.get(projectId);
        return slug != null && mods.containsKey(slug) ? slug : null;
    }

    private static Path findLocal(Path base, String rel) throws IOException {
        int slash = Math.max(rel.lastIndexOf('/'), rel.lastIndexOf('\\'));
        String name = rel.substring(slash + 1);
        Path dir = base.resolve(slash < 0 ? "." : rel.substring(0, slash)).normalize();
        Path p = dir.resolve(name.replace("*", "_")); // nur fuer Meldungen; "*" ist unter Windows im Pfad verboten
        if (!name.contains("*")) {
            p = dir.resolve(name);
            if (!Files.isRegularFile(p)) throw new IOException("Datei fehlt: " + p + " (vorher bauen)");
            return p;
        }
        Path newest = null;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, name)) {
            for (Path f : ds) {
                if (newest == null || Files.getLastModifiedTime(f).compareTo(Files.getLastModifiedTime(newest)) > 0) newest = f;
            }
        }
        if (newest == null) throw new IOException("Keine Datei passt zu " + dir.resolve("") + "/" + name);
        return newest;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
