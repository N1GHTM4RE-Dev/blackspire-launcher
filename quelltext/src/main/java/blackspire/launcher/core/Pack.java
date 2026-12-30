package blackspire.launcher.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ein Modpaket mit eigener Instanz (eigener Spielordner mit mods/, Welten, Optionen).
 * Kommt aus der Paketliste (pakete.json, siehe {@link PackManifest}); {@link #BLACKSPIRE} ist nur der
 * Ersatz, falls keine Paketliste erreichbar ist (dann ohne Mods).
 */
public record Pack(String instance, String title, String mcVersion, String forgeVersion, String version,
                   List<Mod> mods) {

    /**
     * Eine Mod-Datei im Paket.
     * optional = Spieler kann per Haekchen waehlen; defaultOn = Haekchen am Anfang gesetzt;
     * hidden = nur Abhaengigkeit (taucht nicht als Haekchen auf, kommt mit, wenn eine gewaehlte Mod sie braucht).
     */
    public record Mod(String id, String name, String description, String file, String url, String sha1, long size,
                      boolean optional, boolean defaultOn, boolean hidden, List<String> requires) {}

    /** Ersatz ohne Paketliste: gleiche Forge-Version wie in Blackspire_Arcane/gradle.properties. */
    public static final Pack BLACKSPIRE = new Pack("blackspire", "Blackspire Arcane", "1.20.1", "47.4.28", "-", List.of());

    /** Haekchen-Mods (optional und nicht versteckt). */
    public List<Mod> choices() {
        return mods.stream().filter(m -> m.optional() && !m.hidden()).toList();
    }

    /** Alle zu installierenden Mods: Pflicht + gewaehlte + deren Abhaengigkeiten (auch indirekte). */
    public List<Mod> resolve(Set<String> chosenIds) {
        Map<String, Mod> byId = mods.stream().collect(Collectors.toMap(Mod::id, Function.identity(), (a, b) -> a));
        Set<String> result = new LinkedHashSet<>();
        List<String> todo = new ArrayList<>();
        for (Mod m : mods) if (!m.optional() || chosenIds.contains(m.id())) todo.add(m.id());
        while (!todo.isEmpty()) {
            String id = todo.remove(0);
            Mod m = byId.get(id);
            if (m == null || !result.add(id)) continue;
            todo.addAll(m.requires());
        }
        return mods.stream().filter(m -> result.contains(m.id())).toList();
    }
}
