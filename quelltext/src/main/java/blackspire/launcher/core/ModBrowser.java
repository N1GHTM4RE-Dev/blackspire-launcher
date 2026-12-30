package blackspire.launcher.core;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Mod-Browser (seit 0.8.0, Doku: docs/LAUNCHER.md "Mod-Browser"): sucht Forge-Mods auf Modrinth und legt sie
 * zusaetzlich in den Mods-Ordner einer Paket-Instanz. Was der Browser gelegt hat, steht in
 * <Instanz>/browser-mods.json (inkl. mitgeladener Abhaengigkeiten); nur diese Dateien entfernt er wieder.
 * ModSync laesst die Dateien in Ruhe, weil sie nicht in seiner eigenen Liste stehen.
 */
public final class ModBrowser {
    private static final String MODRINTH = "https://api.modrinth.com/v2/";
    private static final String STATE = "browser-mods.json";
    public static final int SEITE = 20;

    /** Ein Suchtreffer. clientSide/serverSide: required, optional, unsupported oder unknown. */
    public record Hit(String id, String slug, String title, String description, String author, long downloads,
                      String iconUrl, String clientSide, String serverSide, String loaders, String gameVersion,
                      String galleryUrl, List<String> categories, long follows) {
        /** Laeuft ohne Installation auf dem Server (reine Client-Mod oder beidseitig optional). */
        public boolean nurClient() {
            return !"unsupported".equals(clientSide) && !"required".equals(serverSide);
        }
    }

    public record Result(int total, List<Hit> hits) {}

    /** Eine vom Browser installierte Datei. dependency = nur als Abhaengigkeit mitgekommen. */
    public record Entry(String id, String title, String file, String sha1, List<String> requires, boolean dependency) {}

    /** installed = neu gelegte Dateien; packMods = Abhaengigkeiten, die im Paket als Haekchen angeboten werden. */
    public record InstallResult(List<String> installed, List<String> packMods) {}

    private ModBrowser() {}

    /** Leere Suche = beliebteste Mods. nurClient filtert Mods heraus, die auch auf dem Server installiert sein muessten. */
    public static Result search(String query, String mc, boolean nurClient, int offset) throws IOException {
        StringBuilder facets = new StringBuilder("[[\"categories:forge\"],[\"versions:" + mc + "\"],[\"project_type:mod\"]");
        if (nurClient) facets.append(",[\"client_side:required\",\"client_side:optional\"],[\"server_side:optional\",\"server_side:unsupported\"]");
        facets.append("]");
        return search(query, facets.toString(), offset);
    }

    /** Modpacks fuer Forge, NeoForge oder Fabric (die Loader, die der Launcher kann). */
    public static Result searchModpacks(String query, int offset) throws IOException {
        return search(query, "[[\"project_type:modpack\"],[\"categories:forge\",\"categories:neoforge\",\"categories:fabric\"]]", offset);
    }

    /** Kategorien, die Modrinth fuer Modpacks anbietet (Facette categories:...), mit deutscher Beschriftung. */
    public static final Map<String, String> MODPACK_KATEGORIEN = new LinkedHashMap<>();
    static {
        MODPACK_KATEGORIEN.put("adventure", "Abenteuer");
        MODPACK_KATEGORIEN.put("magic", "Magie");
        MODPACK_KATEGORIEN.put("technology", "Technik");
        MODPACK_KATEGORIEN.put("quests", "Quests");
        MODPACK_KATEGORIEN.put("multiplayer", "Mehrspieler");
        MODPACK_KATEGORIEN.put("optimization", "Performance");
        MODPACK_KATEGORIEN.put("lightweight", "Leichtgewichtig");
        MODPACK_KATEGORIEN.put("kitchen-sink", "Alles dabei");
        MODPACK_KATEGORIEN.put("challenging", "Herausfordernd");
        MODPACK_KATEGORIEN.put("combat", "Kampf");
    }

    /**
     * Modpack-Suche mit Filtern (seit 0.13.0, Seite "Entdecken").
     * category: Schluessel aus {@link #MODPACK_KATEGORIEN} oder null; loaders: forge/neoforge/fabric (leer = alle drei);
     * mc: Minecraft-Version oder null; index: downloads, relevance, newest, updated, follows (null = automatisch).
     */
    public static Result searchModpacks(String query, String category, Set<String> loaders, String mc, String index,
                                        int offset) throws IOException {
        Set<String> l = loaders == null || loaders.isEmpty() ? Set.of("forge", "neoforge", "fabric") : loaders;
        StringBuilder f = new StringBuilder("[[\"project_type:modpack\"],[");
        f.append(l.stream().map(x -> "\"categories:" + x + "\"").collect(Collectors.joining(",")));
        f.append("]");
        if (category != null && !category.isEmpty()) f.append(",[\"categories:").append(category).append("\"]");
        if (mc != null && !mc.isEmpty()) f.append(",[\"versions:").append(mc).append("\"]");
        f.append("]");
        return search(query, f.toString(), offset, index);
    }

    private static Result search(String query, String facets, int offset) throws IOException {
        return search(query, facets, offset, null);
    }

    private static Result search(String query, String facets, int offset, String index) throws IOException {
        return search(query, facets, offset, index, SEITE);
    }

    private static Result search(String query, String facets, int offset, String index, int limit) throws IOException {
        String q = query == null ? "" : query.trim();
        String idx = index != null ? index : (q.isEmpty() ? "downloads" : "relevance");
        String url = MODRINTH + "search?limit=" + limit + "&offset=" + offset
                + "&index=" + idx
                + (q.isEmpty() ? "" : "&query=" + enc(q)) + "&facets=" + enc(facets);
        JsonObject res = Http.getJson(url).getAsJsonObject();
        List<Hit> hits = new ArrayList<>();
        for (JsonElement el : res.getAsJsonArray("hits")) {
            JsonObject h = el.getAsJsonObject();
            hits.add(new Hit(str(h, "project_id"), str(h, "slug"), str(h, "title"), str(h, "description"), str(h, "author"),
                    h.has("downloads") ? h.get("downloads").getAsLong() : 0, str(h, "icon_url"),
                    str(h, "client_side"), str(h, "server_side"), loaders(h), lastVersion(h),
                    str(h, "featured_gallery").isEmpty() && h.has("gallery") && !h.getAsJsonArray("gallery").isEmpty()
                            ? h.getAsJsonArray("gallery").get(0).getAsString() : str(h, "featured_gallery"),
                    categories(h), h.has("follows") ? h.get("follows").getAsLong() : 0));
        }
        return new Result(res.get("total_hits").getAsInt(), hits);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Seite "Entdecken" (seit 0.13.0): Modpacks, Mods, Ressourcenpakete und Shader mit Kategorien und Zaehlern
    // ---------------------------------------------------------------------------------------------------------

    /** Projektarten der Seite "Entdecken" (Modrinth project_type). */
    public static final String MODPACK = "modpack", MOD = "mod", RESSOURCE = "resourcepack", SHADER = "shader";

    public static final Map<String, String> MOD_KATEGORIEN = new LinkedHashMap<>();
    public static final Map<String, String> RESSOURCEN_KATEGORIEN = new LinkedHashMap<>();
    public static final Map<String, String> SHADER_KATEGORIEN = new LinkedHashMap<>();
    static {
        String[][] mods = {{"magic", "Magie"}, {"technology", "Technik"}, {"adventure", "Abenteuer"}, {"worldgen", "Erkundung"},
                {"decoration", "Dekoration"}, {"equipment", "Ausrüstung"}, {"mobs", "Kreaturen"}, {"storage", "Lager"},
                {"optimization", "Performance"}, {"utility", "QoL & Utility"}};
        for (String[] k : mods) MOD_KATEGORIEN.put(k[0], k[1]);
        String[][] rp = {{"vanilla-like", "Vanilla-nah"}, {"realistic", "Realistisch"}, {"simplistic", "Schlicht"}, {"themed", "Thematisch"},
                {"tweaks", "Verbesserungen"}, {"decoration", "Dekoration"}, {"gui", "Oberfläche"}, {"16x", "16x"}, {"32x", "32x"}, {"64x", "64x"}};
        for (String[] k : rp) RESSOURCEN_KATEGORIEN.put(k[0], k[1]);
        String[][] sh = {{"vanilla-like", "Vanilla-nah"}, {"fantasy", "Fantasy"}, {"realistic", "Realistisch"}, {"semi-realistic", "Halb-realistisch"},
                {"cartoon", "Cartoon"}, {"colored-lighting", "Farbiges Licht"}, {"reflections", "Spiegelungen"}, {"path-tracing", "Path-Tracing"},
                {"low", "Für schwache PCs"}, {"high", "Für starke PCs"}};
        for (String[] k : sh) SHADER_KATEGORIEN.put(k[0], k[1]);
    }

    public static Map<String, String> kategorien(String art) {
        return switch (art) {
            case MOD -> MOD_KATEGORIEN;
            case RESSOURCE -> RESSOURCEN_KATEGORIEN;
            case SHADER -> SHADER_KATEGORIEN;
            default -> MODPACK_KATEGORIEN;
        };
    }

    /** Loader-Filter je Art (Schluessel -> Anzeige); leer = kein Loader-Filter. */
    public static Map<String, String> loaderFilter(String art) {
        Map<String, String> m = new LinkedHashMap<>();
        if (MODPACK.equals(art)) { m.put("forge", "Forge"); m.put("neoforge", "NeoForge"); m.put("fabric", "Fabric"); }
        if (SHADER.equals(art)) { m.put("iris", "Iris / Oculus"); m.put("optifine", "OptiFine"); }
        return m;
    }

    /**
     * Facetten fuer eine Suche. Modpacks: Forge/NeoForge/Fabric (was der Launcher starten kann); Mods: immer Forge
     * (die Blackspire-Pakete sind Forge); Shader: Iris/OptiFine (Oculus auf Forge liest Iris-Shader).
     */
    private static String facets(String art, String category, Set<String> loaders, String mc) {
        StringBuilder f = new StringBuilder("[[\"project_type:" + art + "\"]");
        Set<String> l = loaders == null || loaders.isEmpty() ? loaderFilter(art).keySet() : loaders;
        if (MOD.equals(art)) l = Set.of("forge");
        if (!l.isEmpty()) f.append(",[").append(l.stream().map(x -> "\"categories:" + x + "\"").collect(Collectors.joining(","))).append("]");
        if (category != null && !category.isEmpty()) f.append(",[\"categories:").append(category).append("\"]");
        if (mc != null && !mc.isEmpty()) f.append(",[\"versions:").append(mc).append("\"]");
        return f.append("]").toString();
    }

    public static Result searchProjects(String art, String query, String category, Set<String> loaders, String mc, String index,
                                        int offset) throws IOException {
        return search(query, facets(art, category, loaders, mc), offset, index);
    }

    /** Anzahl der Treffer (fuer die Zaehler neben Kategorien und Loadern). */
    public static int count(String art, String query, String category, Set<String> loaders, String mc) throws IOException {
        return search(query, facets(art, category, loaders, mc), 0, null, 1).total();
    }

    /** Projektseite fuer die Detailansicht (seit V4): echte Modrinth-Daten, nichts erfunden. */
    public record Details(String slug, String title, String description, String body, long downloads, long followers,
                          List<String> categories, List<String> loaders, List<String> gameVersions, String iconUrl,
                          List<Bild> gallery, List<Version> versions, String license, String published, String updated,
                          Map<String, String> links) {}

    public record Bild(String url, String title) {}

    public record Version(String number, String name, String type, List<String> gameVersions, List<String> loaders,
                          String date, long downloads) {}

    public static Details details(String slug) throws IOException {
        JsonObject o = Http.getJson(MODRINTH + "project/" + enc(slug)).getAsJsonObject();
        List<Bild> gallery = new ArrayList<>();
        if (o.has("gallery")) {
            List<JsonObject> g = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("gallery")) g.add(e.getAsJsonObject());
            g.sort((x, y) -> Boolean.compare(y.has("featured") && y.get("featured").getAsBoolean(),
                    x.has("featured") && x.get("featured").getAsBoolean()));
            for (JsonObject e : g) gallery.add(new Bild(str(e, "url"), str(e, "title")));
        }
        List<Version> versions = new ArrayList<>();
        JsonArray vs = Http.getJson(MODRINTH + "project/" + enc(slug) + "/version").getAsJsonArray();
        for (int i = 0; i < Math.min(8, vs.size()); i++) {
            JsonObject v = vs.get(i).getAsJsonObject();
            versions.add(new Version(str(v, "version_number"), str(v, "name"), str(v, "version_type"), strings(v, "game_versions"),
                    strings(v, "loaders"), str(v, "date_published"), v.has("downloads") ? v.get("downloads").getAsLong() : 0));
        }
        Map<String, String> links = new LinkedHashMap<>();
        links.put("Modrinth", "https://modrinth.com/" + str(o, "project_type") + "/" + str(o, "slug"));
        for (String[] k : new String[][]{{"source_url", "Quellcode"}, {"wiki_url", "Wiki"}, {"issues_url", "Fehler melden"}, {"discord_url", "Discord"}}) {
            String u = str(o, k[0]);
            if (!u.isEmpty()) links.put(k[1], u);
        }
        String license = o.has("license") && o.get("license").isJsonObject() ? str(o.getAsJsonObject("license"), "name") : "";
        List<String> cats = new ArrayList<>();
        for (String c : strings(o, "categories")) {
            for (Map<String, String> m : List.of(MODPACK_KATEGORIEN, MOD_KATEGORIEN, RESSOURCEN_KATEGORIEN, SHADER_KATEGORIEN)) {
                if (m.containsKey(c)) { if (!cats.contains(m.get(c))) cats.add(m.get(c)); break; }
            }
        }
        return new Details(str(o, "slug"), str(o, "title"), str(o, "description"), str(o, "body"),
                o.has("downloads") ? o.get("downloads").getAsLong() : 0, o.has("followers") ? o.get("followers").getAsLong() : 0,
                cats, strings(o, "loaders"), strings(o, "game_versions"), str(o, "icon_url"), gallery, versions, license,
                str(o, "published"), str(o, "updated"), links);
    }

    private static List<String> strings(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o.has(k) && o.get(k).isJsonArray()) for (JsonElement e : o.getAsJsonArray(k)) if (!e.isJsonNull()) out.add(e.getAsString());
        return out;
    }

    /** Ein Ressourcenpaket oder Shader, das die Seite "Entdecken" in eine Instanz gelegt hat. */
    public record Inhalt(String slug, String title, String art, String file) {}

    private static final String INHALT_STATE = "browser-inhalte.json";

    /** Zielordner in der Instanz: resourcepacks bzw. shaderpacks. */
    public static Path inhaltOrdner(Path gameDir, String art) {
        return gameDir.resolve(SHADER.equals(art) ? "shaderpacks" : "resourcepacks");
    }

    /**
     * Laedt die neueste passende Datei eines Ressourcenpakets oder Shaders (fuer mc) nach resourcepacks/ bzw. shaderpacks/.
     * Eine aeltere Datei desselben Projekts wird ersetzt. Liste in <Instanz>/browser-inhalte.json.
     */
    public static Inhalt installInhalt(Path gameDir, String art, String slug, String title, String mc, Progress progress) throws IOException {
        String q = "?game_versions=" + enc("[\"" + mc + "\"]")
                + (SHADER.equals(art) ? "&loaders=" + enc("[\"iris\",\"optifine\"]") : "");
        progress.step(title + ": Version suchen");
        JsonArray versions = Http.getJson(MODRINTH + "project/" + slug + "/version" + q).getAsJsonArray();
        if (versions.isEmpty()) throw new IOException(title + " gibt es nicht für Minecraft " + mc + ".");
        JsonObject v = versions.get(0).getAsJsonObject();
        for (JsonElement e : versions) {
            if ("release".equals(e.getAsJsonObject().get("version_type").getAsString())) { v = e.getAsJsonObject(); break; }
        }
        JsonObject file = ManifestBuilder.primaryFile(v);
        String name = file.get("filename").getAsString();
        Path dir = inhaltOrdner(gameDir, art);
        Map<String, Inhalt> state = loadInhalte(gameDir);
        Inhalt old = state.get(slug);
        progress.step(title + " laden");
        progress.progress(0, 1);
        Http.download(file.get("url").getAsString(), dir.resolve(name), file.getAsJsonObject("hashes").get("sha1").getAsString(),
                file.get("size").getAsLong());
        progress.progress(1, 1);
        if (old != null && !old.file().equals(name)) Files.deleteIfExists(inhaltOrdner(gameDir, old.art()).resolve(old.file()));
        Inhalt neu = new Inhalt(slug, title, art, name);
        state.put(slug, neu);
        saveInhalte(gameDir, state);
        progress.log(title + " liegt in " + dir.getFileName() + "/" + name);
        return neu;
    }

    public static Map<String, Inhalt> loadInhalte(Path gameDir) throws IOException {
        Map<String, Inhalt> out = new LinkedHashMap<>();
        Path f = gameDir.resolve(INHALT_STATE);
        if (!Files.isRegularFile(f)) return out;
        for (JsonElement el : JsonParser.parseString(Files.readString(f)).getAsJsonObject().getAsJsonArray("inhalte")) {
            JsonObject o = el.getAsJsonObject();
            Inhalt i = new Inhalt(str(o, "slug"), str(o, "title"), str(o, "art"), str(o, "file"));
            if (Files.isRegularFile(inhaltOrdner(gameDir, i.art()).resolve(i.file()))) out.put(i.slug(), i);
        }
        return out;
    }

    private static void saveInhalte(Path gameDir, Map<String, Inhalt> state) throws IOException {
        JsonArray arr = new JsonArray();
        for (Inhalt i : state.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("slug", i.slug());
            o.addProperty("title", i.title());
            o.addProperty("art", i.art());
            o.addProperty("file", i.file());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("inhalte", arr);
        Files.createDirectories(gameDir);
        Files.writeString(gameDir.resolve(INHALT_STATE), new GsonBuilder().setPrettyPrinting().create().toJson(root));
    }

    /** Laedt die neueste passende Version von slug samt Pflicht-Abhaengigkeiten in <gameDir>/mods. */
    public static InstallResult install(Path gameDir, String slug, String mc, Pack pack, Progress progress) throws IOException {
        Map<String, Pack.Mod> packMods = new LinkedHashMap<>();
        // versteckte Paket-Abhaengigkeiten (z. B. MezzConfig) kann der Spieler nicht anhaken -> wie fremde Mods behandeln
        if (pack != null) for (Pack.Mod m : pack.mods()) if (!m.hidden()) packMods.put(m.id(), m);
        if (packMods.containsKey(slug)) {
            throw new IOException(packMods.get(slug).name() + " gehört schon zum Paket – dort per Häkchen einschalten.");
        }
        Map<String, Pack.Mod> resolved = new LinkedHashMap<>();
        // Pakets-Mods vorab eintragen: Abhaengigkeiten darauf werden dann nicht neu geladen
        resolved.putAll(packMods);
        String main = ManifestBuilder.addModrinth(slug, null, "", mc, false, false, false, resolved, progress);

        Map<String, Entry> state = load(gameDir);
        Path modsDir = gameDir.resolve("mods");
        List<String> installed = new ArrayList<>();
        Set<String> needPack = new LinkedHashSet<>();
        for (Pack.Mod m : resolved.values()) {
            if (m == null) continue;
            if (packMods.containsKey(m.id())) continue;
            boolean dep = !m.id().equals(main);
            Entry old = state.get(m.id());
            if (old != null && old.file().equals(m.file()) && Files.isRegularFile(modsDir.resolve(m.file()))) {
                if (!dep && old.dependency()) state.put(m.id(), new Entry(old.id(), old.title(), old.file(), old.sha1(), old.requires(), false));
                continue;
            }
            if (old != null && !old.file().equals(m.file())) Files.deleteIfExists(modsDir.resolve(old.file()));
            progress.log("Mod-Browser: lade " + m.file());
            Http.download(m.url(), modsDir.resolve(m.file()), m.sha1(), m.size());
            state.put(m.id(), new Entry(m.id(), m.name(), m.file(), m.sha1(), m.requires(), dep && (old == null || old.dependency())));
            installed.add(m.name());
        }
        Pack.Mod mainMod = resolved.get(main);
        collectPackDeps(mainMod, resolved, packMods, needPack, new LinkedHashSet<>());
        save(gameDir, state);
        return new InstallResult(installed, new ArrayList<>(needPack));
    }

    private static void collectPackDeps(Pack.Mod m, Map<String, Pack.Mod> resolved, Map<String, Pack.Mod> packMods,
                                        Set<String> out, Set<String> seen) {
        if (m == null || !seen.add(m.id())) return;
        for (String r : m.requires()) {
            if (packMods.containsKey(r)) {
                Pack.Mod pm = packMods.get(r);
                if (pm.optional()) out.add(r);
            } else {
                collectPackDeps(resolved.get(r), resolved, packMods, out, seen);
            }
        }
    }

    /** Entfernt eine vom Browser installierte Mod und Abhaengigkeiten, die sonst niemand mehr braucht. */
    /**
     * Selbst gewaehlte Browser-Mods (keine reinen Abhaengigkeiten), fuer die es auf Modrinth eine neuere
     * Datei gibt (Vergleich der SHA-1 mit der Datei, die install() heute waehlen wuerde). Seit 0.12.0.
     */
    public static List<Entry> checkUpdates(Path gameDir, String mc) throws IOException {
        List<Entry> out = new ArrayList<>();
        for (Entry e : load(gameDir).values()) {
            if (e.dependency()) continue;
            try {
                JsonObject file = ManifestBuilder.primaryFile(ManifestBuilder.pickForgeVersion(e.id(), mc));
                String sha1 = file.getAsJsonObject("hashes").get("sha1").getAsString();
                if (!sha1.equalsIgnoreCase(e.sha1())) out.add(e);
            } catch (IOException ex) {
                // Projekt weg oder keine passende Version mehr: kein Update anbieten
            }
        }
        return out;
    }

    /** Bringt die genannten Browser-Mods (samt neuer Abhaengigkeiten) auf den neuesten Stand. */
    public static List<String> update(Path gameDir, List<Entry> mods, String mc, Pack pack, Progress progress) throws IOException {
        List<String> changed = new ArrayList<>();
        for (Entry e : mods) {
            progress.step("Aktualisiere " + e.title());
            changed.addAll(install(gameDir, e.id(), mc, pack, progress).installed());
        }
        return changed;
    }

    public static void remove(Path gameDir, String id) throws IOException {
        Map<String, Entry> state = load(gameDir);
        Entry e = state.get(id);
        if (e == null) return;
        Path modsDir = gameDir.resolve("mods");
        Files.deleteIfExists(modsDir.resolve(e.file()));
        state.remove(id);
        boolean changed = true;
        while (changed) { // verwaiste Abhaengigkeiten aufraeumen
            changed = false;
            Set<String> needed = new LinkedHashSet<>();
            for (Entry x : state.values()) needed.addAll(x.requires());
            for (Entry x : new ArrayList<>(state.values())) {
                if (x.dependency() && !needed.contains(x.id())) {
                    Files.deleteIfExists(modsDir.resolve(x.file()));
                    state.remove(x.id());
                    changed = true;
                }
            }
        }
        save(gameDir, state);
    }

    /** Vom Spieler gewaehlte Mods (ohne mitgeladene Abhaengigkeiten). */
    public static List<Entry> list(Path gameDir) throws IOException {
        List<Entry> out = new ArrayList<>();
        for (Entry e : load(gameDir).values()) if (!e.dependency()) out.add(e);
        return out;
    }

    public static Set<String> installedIds(Path gameDir) throws IOException {
        return new LinkedHashSet<>(load(gameDir).keySet());
    }

    private static Map<String, Entry> load(Path gameDir) throws IOException {
        Map<String, Entry> out = new LinkedHashMap<>();
        Path f = gameDir.resolve(STATE);
        if (!Files.isRegularFile(f)) return out;
        JsonObject root = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
        for (JsonElement el : root.getAsJsonArray("mods")) {
            JsonObject o = el.getAsJsonObject();
            List<String> req = new ArrayList<>();
            if (o.has("requires")) for (JsonElement r : o.getAsJsonArray("requires")) req.add(r.getAsString());
            Entry e = new Entry(str(o, "id"), str(o, "title"), str(o, "file"), str(o, "sha1"), req,
                    o.has("dependency") && o.get("dependency").getAsBoolean());
            out.put(e.id(), e);
        }
        return out;
    }

    private static void save(Path gameDir, Map<String, Entry> state) throws IOException {
        JsonArray arr = new JsonArray();
        for (Entry e : state.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", e.id());
            o.addProperty("title", e.title());
            o.addProperty("file", e.file());
            o.addProperty("sha1", e.sha1());
            JsonArray r = new JsonArray();
            e.requires().forEach(r::add);
            o.add("requires", r);
            o.addProperty("dependency", e.dependency());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("mods", arr);
        Files.createDirectories(gameDir);
        Files.writeString(gameDir.resolve(STATE), new GsonBuilder().setPrettyPrinting().create().toJson(root));
    }

    private static String loaders(JsonObject h) {
        List<String> out = new ArrayList<>();
        if (h.has("categories")) for (JsonElement c : h.getAsJsonArray("categories")) {
            switch (c.getAsString()) {
                case "forge" -> out.add("Forge");
                case "fabric" -> out.add("Fabric");
                case "neoforge" -> out.add("NeoForge");
                case "quilt" -> out.add("Quilt");
                default -> { }
            }
        }
        return String.join(", ", out);
    }

    private static List<String> categories(JsonObject h) {
        List<String> out = new ArrayList<>();
        if (h.has("display_categories")) for (JsonElement c : h.getAsJsonArray("display_categories")) {
            String k = c.getAsString();
            for (Map<String, String> m : List.of(MODPACK_KATEGORIEN, MOD_KATEGORIEN, RESSOURCEN_KATEGORIEN, SHADER_KATEGORIEN)) {
                if (m.containsKey(k)) { if (!out.contains(m.get(k))) out.add(m.get(k)); break; }
            }
        }
        return out;
    }

    /** Neueste Minecraft-Version eines Treffers (Modrinth liefert sie aufsteigend). */
    private static String lastVersion(JsonObject h) {
        if (!h.has("versions")) return "";
        JsonArray v = h.getAsJsonArray("versions");
        return v.isEmpty() ? "" : v.get(v.size() - 1).getAsString();
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
