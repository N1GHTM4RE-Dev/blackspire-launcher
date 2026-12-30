package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Paketliste (pakete.json). Woher sie kommt, in dieser Reihenfolge:
 * 1. -Dblackspire.launcher.manifest=<URL oder Dateipfad>
 * 2. <Launcher-Ordner>/pakete.json (lokaler Test, nur wenn die Datei existiert)
 * 3. {@link LauncherInfo#MANIFEST_URL} (oeffentliches Download-Repo); bei Erfolg Kopie nach
 *    <Launcher-Ordner>/pakete-cache.json, die ohne Internet verwendet wird
 * Format siehe docs/LAUNCHER.md, erzeugt wird sie mit "cli manifest" ({@link ManifestBuilder}).
 */
public final class PackManifest {
    public static final int FORMAT = 1;

    private PackManifest() {}

    /** Laedt die Paketliste; null, wenn keine Quelle eingerichtet ist. */
    public static List<Pack> load(LauncherPaths paths) throws IOException {
        String src = System.getProperty("blackspire.launcher.manifest");
        Path local = paths.root.resolve("pakete.json");
        if ((src == null || src.isBlank()) && Files.isRegularFile(local)) src = local.toString();
        if (src == null || src.isBlank()) src = LauncherInfo.MANIFEST_URL;
        if (src == null || src.isBlank()) return null;
        if (!src.startsWith("http://") && !src.startsWith("https://")) {
            return parse(JsonParser.parseString(Files.readString(Path.of(src))).getAsJsonObject());
        }
        Path cache = paths.root.resolve("pakete-cache.json");
        try {
            String text = Http.getString(src);
            List<Pack> packs = parse(JsonParser.parseString(text).getAsJsonObject()); // erst pruefen, dann sichern
            Files.createDirectories(paths.root);
            Files.writeString(cache, text);
            return packs;
        } catch (IOException | RuntimeException e) {
            if (!Files.isRegularFile(cache)) throw e instanceof IOException io ? io : new IOException(e.getMessage(), e);
            // ohne Internet: letzte bekannte Paketliste (die Mods selbst liegen dann meist schon in der Instanz)
            return parse(JsonParser.parseString(Files.readString(cache)).getAsJsonObject());
        }
    }

    public static List<Pack> parse(JsonObject root) throws IOException {
        int format = root.has("format") ? root.get("format").getAsInt() : 0;
        if (format > FORMAT) throw new IOException("Paketliste ist neuer als dieser Launcher - bitte Launcher aktualisieren");
        List<Pack> packs = new ArrayList<>();
        for (JsonElement el : root.getAsJsonArray("packs")) {
            JsonObject p = el.getAsJsonObject();
            List<Pack.Mod> mods = new ArrayList<>();
            for (JsonElement me : p.getAsJsonArray("mods")) {
                JsonObject m = me.getAsJsonObject();
                List<String> req = new ArrayList<>();
                if (m.has("requires")) for (JsonElement r : m.getAsJsonArray("requires")) req.add(r.getAsString());
                String file = m.get("file").getAsString();
                if (file.contains("/") || file.contains("\\") || file.startsWith(".")) {
                    throw new IOException("Ungültiger Dateiname in der Paketliste: " + file);
                }
                mods.add(new Pack.Mod(m.get("id").getAsString(), str(m, "name", m.get("id").getAsString()),
                        str(m, "description", ""), file, m.get("url").getAsString(), str(m, "sha1", null),
                        m.has("size") ? m.get("size").getAsLong() : -1, bool(m, "optional"), bool(m, "default"),
                        bool(m, "hidden"), req));
            }
            packs.add(new Pack(p.get("id").getAsString(), p.get("title").getAsString(), p.get("mc").getAsString(),
                    p.get("forge").getAsString(), str(p, "version", "-"), mods));
        }
        return packs;
    }

    public static JsonObject toJson(List<Pack> packs) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        JsonArray arr = new JsonArray();
        for (Pack p : packs) {
            JsonObject o = new JsonObject();
            o.addProperty("id", p.instance());
            o.addProperty("title", p.title());
            o.addProperty("mc", p.mcVersion());
            o.addProperty("forge", p.forgeVersion());
            o.addProperty("version", p.version());
            JsonArray mods = new JsonArray();
            for (Pack.Mod m : p.mods()) {
                JsonObject mo = new JsonObject();
                mo.addProperty("id", m.id());
                mo.addProperty("name", m.name());
                if (!m.description().isEmpty()) mo.addProperty("description", m.description());
                mo.addProperty("file", m.file());
                mo.addProperty("url", m.url());
                mo.addProperty("sha1", m.sha1());
                mo.addProperty("size", m.size());
                if (m.optional()) mo.addProperty("optional", true);
                if (m.defaultOn()) mo.addProperty("default", true);
                if (m.hidden()) mo.addProperty("hidden", true);
                if (!m.requires().isEmpty()) {
                    JsonArray r = new JsonArray();
                    m.requires().forEach(r::add);
                    mo.add("requires", r);
                }
                mods.add(mo);
            }
            o.add("mods", mods);
            arr.add(o);
        }
        root.add("packs", arr);
        return root;
    }

    private static String str(JsonObject o, String k, String def) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def;
    }

    private static boolean bool(JsonObject o, String k) {
        return o.has(k) && o.get(k).getAsBoolean();
    }
}
