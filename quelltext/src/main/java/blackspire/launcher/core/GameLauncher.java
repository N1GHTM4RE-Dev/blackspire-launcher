package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Baut den Java-Startbefehl aus der Versionsdatei und startet Minecraft. */
public final class GameLauncher {

    /**
     * width/height 0 = Standardgroesse; extraJvm = zusaetzliche Java-Argumente aus den Einstellungen
     * (durch Leerzeichen getrennt, "..." fuer Werte mit Leerzeichen).
     * server = Adresse "host[:port]", mit der das Spiel direkt verbindet (null = Hauptmenue).
     */
    public record Options(int maxRamMb, int width, int height, boolean fullscreen, String extraJvm, String server) {
        public Options(int maxRamMb) { this(maxRamMb, 0, 0, false, "", null); }
    }

    private GameLauncher() {}

    public static List<String> buildCommand(Path java, VanillaInstaller.Prepared prep, Account account,
                                            Path gameDir, LauncherPaths paths, Options opt) {
        JsonObject json = prep.json();
        Map<String, String> vars = new HashMap<>();
        vars.put("auth_player_name", account.name());
        vars.put("version_name", prep.id());
        vars.put("game_directory", gameDir.toString());
        vars.put("assets_root", paths.assets().toString());
        vars.put("game_assets", prep.gameAssets().toString());
        vars.put("assets_index_name", prep.assetIndex());
        vars.put("auth_uuid", account.uuid());
        vars.put("auth_access_token", account.accessToken());
        vars.put("auth_session", account.accessToken());
        vars.put("clientid", MicrosoftAuth.clientId());
        vars.put("auth_xuid", account.xuid());
        vars.put("user_type", account.userType());
        vars.put("user_properties", "{}");
        vars.put("version_type", json.has("type") ? json.get("type").getAsString() : "release");
        vars.put("natives_directory", prep.nativesDir().toString());
        vars.put("launcher_name", LauncherInfo.NAME);
        vars.put("launcher_version", LauncherInfo.VERSION);
        vars.put("library_directory", paths.libraries().toString());
        vars.put("classpath_separator", Platform.CLASSPATH_SEPARATOR);
        vars.put("classpath", prep.classpath().stream().map(Path::toString)
                .collect(Collectors.joining(Platform.CLASSPATH_SEPARATOR)));

        List<String> cmd = new ArrayList<>();
        cmd.add(java.toString());
        cmd.add("-Xmx" + opt.maxRamMb() + "M");
        cmd.add("-Xms512M");
        cmd.addAll(splitArgs(opt.extraJvm()));

        List<String> jvm = new ArrayList<>();
        List<String> game = new ArrayList<>();
        if (json.has("arguments")) {
            JsonObject args = json.getAsJsonObject("arguments");
            collect(args.getAsJsonArray("jvm"), jvm);
            collect(args.getAsJsonArray("game"), game);
        } else {
            // Alte Versionen (bis 1.12): feste JVM-Argumente, Spielargumente als ein String
            if (Platform.OS.equals("windows")) {
                jvm.add("-XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump");
            }
            jvm.add("-Djava.library.path=${natives_directory}");
            jvm.add("-cp");
            jvm.add("${classpath}");
            for (String s : json.get("minecraftArguments").getAsString().split(" ")) if (!s.isEmpty()) game.add(s);
        }
        for (String s : jvm) cmd.add(fill(s, vars));
        if (prep.loggingArgument() != null) cmd.add(prep.loggingArgument());
        cmd.add(json.get("mainClass").getAsString());
        for (String s : game) cmd.add(fill(s, vars));
        // Fenstergroesse: die "has_custom_resolution"-Argumente der Versionsdatei werden nie gesammelt,
        // darum hier selbst anhaengen (verstehen alle Versionen)
        if (opt.fullscreen()) cmd.add("--fullscreen");
        else if (opt.width() > 0 && opt.height() > 0) {
            cmd.add("--width"); cmd.add(String.valueOf(opt.width()));
            cmd.add("--height"); cmd.add(String.valueOf(opt.height()));
        }
        cmd.addAll(joinArgs(json, opt.server()));
        return cmd;
    }

    /**
     * Direkt beitreten: ab 1.20 "--quickPlayMultiplayer host:port" (Quick Play), aeltere Versionen
     * "--server host --port port". Erkennung ueber die Versionsdatei (enthaelt dann quick_play).
     */
    static List<String> joinArgs(JsonObject json, String server) {
        if (server == null || server.isBlank()) return List.of();
        ServerStatus.Ziel z = ServerStatus.parse(server);
        if (json.toString().contains("quickPlayMultiplayer")) {
            String host = z.host().contains(":") ? "[" + z.host() + "]" : z.host();
            return List.of("--quickPlayMultiplayer", z.port() > 0 ? host + ":" + z.port() : host);
        }
        return List.of("--server", z.host(), "--port", String.valueOf(z.port() > 0 ? z.port() : 25565));
    }

    /** Zerlegt Argumente an Leerzeichen; "..." haelt Werte mit Leerzeichen zusammen. */
    static List<String> splitArgs(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        StringBuilder cur = new StringBuilder();
        boolean quoted = false, any = false;
        for (char c : s.toCharArray()) {
            if (c == '"') { quoted = !quoted; any = true; }
            else if (Character.isWhitespace(c) && !quoted) {
                if (any) { out.add(cur.toString()); cur.setLength(0); any = false; }
            } else { cur.append(c); any = true; }
        }
        if (any) out.add(cur.toString());
        return out;
    }

    /** Startet das Spiel und leitet die Ausgabe an progress.log weiter. Gibt den Prozess zurueck. */
    public static Process start(List<String> cmd, Path gameDir, Progress progress) throws IOException {
        Files.createDirectories(gameDir);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(gameDir.toFile()).redirectErrorStream(true);
        Process p = pb.start();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) progress.log(line);
            } catch (IOException ignored) {
                // Prozess beendet
            }
        }, "minecraft-ausgabe");
        reader.setDaemon(true);
        reader.start();
        return p;
    }

    private static void collect(JsonArray arr, List<String> out) {
        if (arr == null) return;
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                out.add(el.getAsString());
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            if (!Platform.rulesAllow(o.getAsJsonArray("rules"), Map.of())) continue;
            JsonElement v = o.get("value");
            if (v.isJsonArray()) for (JsonElement s : v.getAsJsonArray()) out.add(s.getAsString());
            else out.add(v.getAsString());
        }
    }

    private static String fill(String s, Map<String, String> vars) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            int start = s.indexOf("${", i);
            if (start < 0) { sb.append(s, i, s.length()); break; }
            int end = s.indexOf('}', start);
            if (end < 0) { sb.append(s, i, s.length()); break; }
            sb.append(s, i, start);
            String key = s.substring(start + 2, end);
            sb.append(vars.getOrDefault(key, ""));
            i = end + 1;
        }
        return sb.toString();
    }
}
