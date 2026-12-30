package blackspire.launcher.core;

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
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Fabric-Loader (seit 0.9.0, fuer Modpacks): holt das Startprofil von meta.fabricmc.net, laedt die
 * Fabric-Bibliotheken und legt sie vor die Vanilla-Bibliotheken. Keine Processors noetig (anders als Forge).
 */
public final class FabricInstaller {
    private static final String META = "https://meta.fabricmc.net/v2/versions/loader/";
    private static final String MAVEN = "https://maven.fabricmc.net/";
    private final LauncherPaths paths;

    public FabricInstaller(LauncherPaths paths) {
        this.paths = paths;
    }

    public VanillaInstaller.Prepared install(VersionList.Entry vanillaEntry, String loaderVersion, Path gameDir,
                                             Progress progress) throws IOException {
        String mc = vanillaEntry.id();
        VanillaInstaller.Prepared vanilla = new VanillaInstaller(paths).install(vanillaEntry, gameDir, progress);

        progress.step("Fabric " + loaderVersion + " laden");
        String url = META + enc(mc) + "/" + enc(loaderVersion) + "/profile/json";
        JsonObject profile = JsonParser.parseString(Http.getString(url)).getAsJsonObject();
        String id = profile.get("id").getAsString();
        Files.createDirectories(paths.versionDir(id));
        Files.writeString(paths.versionJson(id), profile.toString());

        DownloadBatch batch = new DownloadBatch();
        Set<Path> cp = new LinkedHashSet<>();
        for (JsonElement el : profile.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            String path = ForgeInstaller.mavenPath(lib.get("name").getAsString());
            String base = lib.has("url") ? lib.get("url").getAsString() : MAVEN;
            if (!base.endsWith("/")) base += "/";
            Path target = paths.libraries().resolve(path);
            batch.add(base + path, target, lib.has("sha1") ? lib.get("sha1").getAsString() : null,
                    lib.has("size") ? lib.get("size").getAsLong() : -1);
            cp.add(target);
        }
        batch.run(progress);

        JsonObject merged = vanilla.json().deepCopy();
        merged.addProperty("id", id);
        merged.add("mainClass", profile.get("mainClass"));
        if (profile.has("arguments")) {
            JsonObject args = merged.has("arguments") ? merged.getAsJsonObject("arguments") : new JsonObject();
            JsonObject fa = profile.getAsJsonObject("arguments");
            for (String kind : new String[]{"jvm", "game"}) {
                JsonArray target = args.has(kind) ? args.getAsJsonArray(kind) : new JsonArray();
                if (fa.has(kind)) target.addAll(fa.getAsJsonArray(kind));
                args.add(kind, target);
            }
            merged.add("arguments", args);
        }
        cp.addAll(vanilla.classpath()); // Vanilla-Bibliotheken und die Spiel-JAR (Fabric nutzt die unveraenderte JAR)
        return new VanillaInstaller.Prepared(id, merged, new ArrayList<>(cp), vanilla.nativesDir(), vanilla.assetIndex(),
                vanilla.gameAssets(), vanilla.loggingArgument(), vanilla.javaComponent());
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
