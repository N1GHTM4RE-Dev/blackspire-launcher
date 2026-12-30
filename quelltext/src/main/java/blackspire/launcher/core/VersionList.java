package blackspire.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Liste aller Minecraft-Java-Versionen aus Mojangs Versionsmanifest. */
public final class VersionList {
    public static final String MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    /** type: release, snapshot, old_beta, old_alpha */
    public record Entry(String id, String type, String url, String sha1, String releaseTime) {
        @Override public String toString() { return id; }
    }

    public final String latestRelease;
    public final String latestSnapshot;
    public final List<Entry> versions;

    private VersionList(String latestRelease, String latestSnapshot, List<Entry> versions) {
        this.latestRelease = latestRelease;
        this.latestSnapshot = latestSnapshot;
        this.versions = versions;
    }

    public static VersionList fetch() throws IOException {
        JsonObject root = Http.getJson(MANIFEST_URL).getAsJsonObject();
        JsonObject latest = root.getAsJsonObject("latest");
        List<Entry> list = new ArrayList<>();
        for (JsonElement el : root.getAsJsonArray("versions")) {
            JsonObject v = el.getAsJsonObject();
            list.add(new Entry(v.get("id").getAsString(), v.get("type").getAsString(), v.get("url").getAsString(),
                    v.has("sha1") ? v.get("sha1").getAsString() : null, v.get("releaseTime").getAsString()));
        }
        return new VersionList(latest.get("release").getAsString(), latest.get("snapshot").getAsString(), list);
    }

    public Entry find(String id) {
        for (Entry e : versions) if (e.id().equals(id)) return e;
        return null;
    }
}
