package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Gleicht den mods-Ordner einer Instanz mit der Paketliste ab:
 * fehlende oder veraltete Mods laden (SHA-1-Pruefung), abgewaehlte bzw. aus dem Paket entfernte Mods loeschen.
 * Nur Dateien, die der Launcher selbst gelegt hat (Liste in .blackspire-mods.json), werden geloescht -
 * eigene Mods des Spielers im Ordner bleiben unangetastet.
 */
public final class ModSync {
    private static final String STATE = ".blackspire-mods.json";

    private ModSync() {}

    public static void sync(Path gameDir, List<Pack.Mod> wanted, Progress progress) throws IOException {
        Path mods = gameDir.resolve("mods");
        Files.createDirectories(mods);
        Path stateFile = gameDir.resolve(STATE);

        Set<String> before = new HashSet<>();
        if (Files.isRegularFile(stateFile)) {
            for (JsonElement e : JsonParser.parseString(Files.readString(stateFile)).getAsJsonArray()) before.add(e.getAsString());
        }
        Set<String> now = new HashSet<>();
        for (Pack.Mod m : wanted) now.add(m.file());

        for (String old : before) {
            if (!now.contains(old) && Files.deleteIfExists(mods.resolve(old))) progress.log("Mod entfernt: " + old);
        }

        progress.step("Mods prüfen (" + wanted.size() + ")");
        DownloadBatch batch = new DownloadBatch();
        for (Pack.Mod m : wanted) {
            Path target = mods.resolve(m.file());
            if (Files.isRegularFile(target) && m.sha1() != null && !m.sha1().equalsIgnoreCase(Http.sha1(target))) {
                Files.delete(target); // alte Version -> neu laden
                progress.log("Mod wird aktualisiert: " + m.file());
            } else if (!Files.isRegularFile(target)) {
                progress.log("Mod wird geladen: " + m.file());
            }
            batch.add(m.url(), target, m.sha1(), m.size());
        }
        progress.step("Mods laden");
        batch.run(progress);

        JsonArray state = new JsonArray();
        now.stream().sorted().forEach(state::add);
        Files.writeString(stateFile, state.toString());
    }
}
