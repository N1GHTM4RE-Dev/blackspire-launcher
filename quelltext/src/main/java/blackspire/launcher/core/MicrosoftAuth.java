package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Offizielle Microsoft-Anmeldung fuer Minecraft: Java Edition.
 *
 * Ablauf (nur Microsoft-/Xbox-/Mojang-Dienste, kein Passwort geht durch den Launcher):
 * 1. Geraetecode bei login.microsoftonline.com anfordern; der Spieler gibt ihn auf der Microsoft-Seite
 *    ein (Adresse kommt von Microsoft, z. B. microsoft.com/link) und meldet sich dort selbst an.
 * 2. Microsoft-Token -> Xbox Live (user.auth.xboxlive.com) -> XSTS (xsts.auth.xboxlive.com).
 * 3. XSTS -> Minecraft-Token (api.minecraftservices.com/authentication/login_with_xbox).
 * 4. Besitz pruefen: Berechtigungen (entitlements/mcstore) UND Minecraft-Profil muessen vorhanden sein.
 *    Ohne Besitz gibt es kein Konto und damit keinen Spielstart.
 *
 * Client-ID: ausschliesslich die eigene Azure-App von Blackspire Studios aus
 * src/main/resources/blackspire/launcher/microsoft.properties. Es gibt keinen Ersatz und keine fremde ID.
 * Tokens werden nie protokolliert; Fehlermeldungen enthalten nur Statuscodes und Fehlerkennungen.
 */
public final class MicrosoftAuth {

    private static final String DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String SCOPE = "XboxLive.signin offline_access";
    private static final String XBL_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_ENTITLEMENTS_URL = "https://api.minecraftservices.com/entitlements/mcstore";
    private static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private MicrosoftAuth() {}

    /** Geraetecode-Anfrage: Code und Adresse zeigt der Launcher dem Spieler an. */
    public record DeviceCode(String userCode, String verificationUri, String deviceCode, int intervalSec, long expiresAtMs) {}

    /** Microsoft-Tokens (bleiben im Speicher; nur das Refresh-Token wird verschluesselt abgelegt). */
    public record MsTokens(String accessToken, String refreshToken) {}

    /** Ergebnis einer vollstaendigen, besitzgeprueften Anmeldung. */
    public record Session(String name, String uuid, String minecraftToken, String xuid, long expiresAtMs) {}

    /** Verstaendlicher Fehler fuer den Spieler (ohne Tokens). */
    public static final class AuthException extends IOException {
        public AuthException(String message) { super(message); }
    }

    /** Gespeicherte Anmeldung ungueltig (abgelaufen oder bei Microsoft widerrufen). */
    public static final class AbgelaufenException extends IOException {
        public AbgelaufenException(String message) { super(message); }
    }

    // ------------------------------------------------------------------------------------------
    // Client-ID der eigenen Azure-App
    // ------------------------------------------------------------------------------------------

    private static volatile String clientId;

    /** Client-ID aus microsoft.properties, oder "" wenn in dieser Version keine eingetragen ist. */
    public static String clientId() {
        String c = clientId;
        if (c != null) return c;
        Properties p = new Properties();
        try (InputStream in = MicrosoftAuth.class.getResourceAsStream("/blackspire/launcher/microsoft.properties")) {
            if (in != null) p.load(in);
        } catch (IOException ignored) {
            // keine Datei = keine Anmeldung moeglich
        }
        c = p.getProperty("clientId", "").trim();
        if (!c.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) c = "";
        clientId = c;
        return c;
    }

    public static boolean configured() { return !clientId().isEmpty(); }

    private static String requireClientId() throws AuthException {
        String c = clientId();
        if (c.isEmpty()) {
            throw new AuthException("In dieser Launcher-Version ist keine Microsoft-App-ID eingetragen. "
                    + "Die Anmeldung ist darum nicht möglich.");
        }
        return c;
    }

    // ------------------------------------------------------------------------------------------
    // 1. Microsoft (Geraetecode)
    // ------------------------------------------------------------------------------------------

    public static DeviceCode requestDeviceCode() throws IOException {
        JsonObject o = postForm(DEVICE_CODE_URL, Map.of("client_id", requireClientId(), "scope", SCOPE), "Microsoft");
        if (!o.has("device_code")) throw new AuthException("Microsoft hat keinen Anmeldecode geliefert" + errorSuffix(o));
        int interval = o.has("interval") ? o.get("interval").getAsInt() : 5;
        long expires = System.currentTimeMillis() + (o.has("expires_in") ? o.get("expires_in").getAsLong() : 900) * 1000L;
        return new DeviceCode(o.get("user_code").getAsString(), o.get("verification_uri").getAsString(),
                o.get("device_code").getAsString(), Math.max(1, interval), expires);
    }

    /**
     * Wartet, bis der Spieler die Anmeldung auf der Microsoft-Seite abgeschlossen hat.
     * cancelled: liefert true, wenn der Spieler im Launcher abgebrochen hat.
     */
    public static MsTokens awaitDeviceLogin(DeviceCode code, BooleanSupplier cancelled) throws IOException, InterruptedException {
        String id = requireClientId();
        int interval = code.intervalSec();
        while (true) {
            for (int i = 0; i < interval * 10; i++) {
                if (cancelled.getAsBoolean()) throw new InterruptedException("Anmeldung abgebrochen");
                Thread.sleep(100);
            }
            if (System.currentTimeMillis() > code.expiresAtMs()) {
                throw new AuthException("Der Anmeldecode ist abgelaufen. Bitte noch einmal auf „Mit Microsoft anmelden“ klicken.");
            }
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
            form.put("client_id", id);
            form.put("device_code", code.deviceCode());
            JsonObject o = postFormRaw(TOKEN_URL, form);
            if (o.has("access_token")) return tokens(o);
            String err = o.has("error") ? o.get("error").getAsString() : "";
            switch (err) {
                case "authorization_pending" -> { }
                case "slow_down" -> interval += 5;
                case "authorization_declined" -> throw new AuthException("Die Anmeldung wurde bei Microsoft abgelehnt.");
                case "expired_token" -> throw new AuthException("Der Anmeldecode ist abgelaufen. Bitte noch einmal versuchen.");
                case "bad_verification_code" -> throw new AuthException("Microsoft kennt diesen Anmeldecode nicht. Bitte noch einmal versuchen.");
                default -> throw new AuthException("Microsoft-Anmeldung fehlgeschlagen" + errorSuffix(o));
            }
        }
    }

    /** Neue Microsoft-Tokens mit dem gespeicherten Refresh-Token (ohne erneute Eingabe). */
    public static MsTokens refresh(String refreshToken) throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", requireClientId());
        form.put("refresh_token", refreshToken);
        form.put("scope", SCOPE);
        JsonObject o = postFormRaw(TOKEN_URL, form);
        if (!o.has("access_token")) {
            throw new AbgelaufenException("Die gespeicherte Anmeldung ist abgelaufen. Bitte neu mit Microsoft anmelden" + errorSuffix(o));
        }
        return tokens(o);
    }

    private static MsTokens tokens(JsonObject o) {
        return new MsTokens(o.get("access_token").getAsString(),
                o.has("refresh_token") ? o.get("refresh_token").getAsString() : null);
    }

    // ------------------------------------------------------------------------------------------
    // 2.-4. Xbox Live, XSTS, Minecraft, Besitzpruefung
    // ------------------------------------------------------------------------------------------

    /** Vom Microsoft-Token bis zum besitzgeprueften Minecraft-Konto. step meldet den Fortschritt. */
    public static Session minecraftLogin(String msAccessToken, java.util.function.Consumer<String> step) throws IOException {
        step.accept("Xbox Live wird angemeldet ...");
        JsonObject xblReq = new JsonObject();
        JsonObject props = new JsonObject();
        props.addProperty("AuthMethod", "RPS");
        props.addProperty("SiteName", "user.auth.xboxlive.com");
        props.addProperty("RpsTicket", "d=" + msAccessToken);
        xblReq.add("Properties", props);
        xblReq.addProperty("RelyingParty", "http://auth.xboxlive.com");
        xblReq.addProperty("TokenType", "JWT");
        Resp xbl = postJson(XBL_URL, xblReq, null);
        if (xbl.status != 200) throw new AuthException("Xbox-Live-Anmeldung fehlgeschlagen (HTTP " + xbl.status + ").");
        String xblToken = xbl.json.get("Token").getAsString();

        step.accept("Xbox-Berechtigung wird geprüft ...");
        JsonObject xstsReq = new JsonObject();
        JsonObject xp = new JsonObject();
        xp.addProperty("SandboxId", "RETAIL");
        JsonArray ut = new JsonArray();
        ut.add(xblToken);
        xp.add("UserTokens", ut);
        xstsReq.add("Properties", xp);
        xstsReq.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        xstsReq.addProperty("TokenType", "JWT");
        Resp xsts = postJson(XSTS_URL, xstsReq, null);
        if (xsts.status == 401) throw new AuthException(xstsError(xsts.json));
        if (xsts.status != 200) throw new AuthException("Xbox-Berechtigung fehlgeschlagen (HTTP " + xsts.status + ").");
        String xstsToken = xsts.json.get("Token").getAsString();
        JsonObject claim = xsts.json.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject();
        String uhs = claim.get("uhs").getAsString();
        String xuid = claim.has("xid") ? claim.get("xid").getAsString() : "";

        step.accept("Minecraft-Dienste werden angemeldet ...");
        JsonObject mcReq = new JsonObject();
        mcReq.addProperty("identityToken", "XBL3.0 x=" + uhs + ";" + xstsToken);
        Resp mc = postJson(MC_LOGIN_URL, mcReq, null);
        if (mc.status == 403) {
            throw new AuthException("Die Minecraft-Dienste haben die Anmeldung abgelehnt (HTTP 403). Diese Launcher-Version "
                    + "ist noch nicht von Mojang für die Anmeldung freigegeben.");
        }
        if (mc.status != 200 || !mc.json.has("access_token")) {
            throw new AuthException("Anmeldung bei den Minecraft-Diensten fehlgeschlagen (HTTP " + mc.status + ").");
        }
        String mcToken = mc.json.get("access_token").getAsString();
        long expires = System.currentTimeMillis() + (mc.json.has("expires_in") ? mc.json.get("expires_in").getAsLong() : 86400) * 1000L;

        step.accept("Besitz von Minecraft: Java Edition wird geprüft ...");
        Resp ent = get(MC_ENTITLEMENTS_URL, mcToken);
        if (ent.status != 200) throw new AuthException("Besitzprüfung fehlgeschlagen (HTTP " + ent.status + ").");
        if (!ownsJavaEdition(ent.json)) {
            throw new AuthException("Mit diesem Microsoft-Konto ist kein Kauf von Minecraft: Java Edition verknüpft. "
                    + "Ohne Kauf kann der Blackspire Launcher kein Spiel starten.");
        }
        Resp prof = get(MC_PROFILE_URL, mcToken);
        if (prof.status == 404) {
            throw new AuthException("Dieses Konto hat noch kein Minecraft-Profil (Spielernamen). "
                    + "Lege es zuerst auf minecraft.net an und melde dich dann erneut an.");
        }
        if (prof.status != 200 || !prof.json.has("id") || !prof.json.has("name")) {
            throw new AuthException("Minecraft-Profil konnte nicht geladen werden (HTTP " + prof.status + ").");
        }
        return new Session(prof.json.get("name").getAsString(), prof.json.get("id").getAsString(), mcToken, xuid, expires);
    }

    /** Berechtigung fuer die Java Edition (Kauf oder Game Pass laut Mojang-Dienst). */
    static boolean ownsJavaEdition(JsonObject entitlements) {
        if (entitlements == null || !entitlements.has("items")) return false;
        for (JsonElement el : entitlements.getAsJsonArray("items")) {
            if (!el.isJsonObject() || !el.getAsJsonObject().has("name")) continue;
            String n = el.getAsJsonObject().get("name").getAsString();
            if (n.equals("product_minecraft") || n.equals("game_minecraft")) return true;
        }
        return false;
    }

    private static String xstsError(JsonObject o) {
        long code = o != null && o.has("XErr") ? o.get("XErr").getAsLong() : 0;
        if (code == 2148916233L) return "Dieses Microsoft-Konto hat noch kein Xbox-Profil. Melde dich einmal auf xbox.com an und versuche es erneut.";
        if (code == 2148916235L) return "Xbox Live ist in deinem Land nicht verfügbar.";
        if (code == 2148916236L || code == 2148916237L) return "Für dieses Konto ist eine Altersbestätigung bei Xbox nötig.";
        if (code == 2148916238L) return "Dies ist ein Kinderkonto. Ein Erwachsener muss es zuerst einer Microsoft-Familie hinzufügen.";
        return "Xbox-Berechtigung verweigert" + (code != 0 ? " (Fehler " + code + ")." : ".");
    }

    // ------------------------------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------------------------------

    private record Resp(int status, JsonObject json) {}

    private static JsonObject postForm(String url, Map<String, String> form, String what) throws IOException {
        JsonObject o = postFormRaw(url, form);
        if (o.has("error")) throw new AuthException(what + "-Anmeldung fehlgeschlagen" + errorSuffix(o));
        return o;
    }

    private static JsonObject postFormRaw(String url, Map<String, String> form) throws IOException {
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return send(req).json;
    }

    private static Resp postJson(String url, JsonObject body, String bearer) throws IOException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        return send(b.build());
    }

    private static Resp get(String url, String bearer) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + bearer).GET().build();
        return send(req);
    }

    private static Resp send(HttpRequest req) throws IOException {
        HttpResponse<String> r;
        try {
            r = CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Anmeldung unterbrochen", e);
        } catch (IOException e) {
            throw new AuthException("Keine Verbindung zu " + req.uri().getHost() + ". Bitte Internetverbindung prüfen.");
        }
        JsonObject json = new JsonObject();
        String s = r.body();
        if (s != null && !s.isBlank()) {
            try {
                JsonElement el = JsonParser.parseString(s);
                if (el.isJsonObject()) json = el.getAsJsonObject();
            } catch (RuntimeException ignored) {
                // kein JSON (z. B. leere 401-Antwort)
            }
        }
        return new Resp(r.statusCode(), json);
    }

    /** Nur die Fehlerkennung von Microsoft, nie Tokens oder lange Beschreibungen. */
    private static String errorSuffix(JsonObject o) {
        if (o == null || !o.has("error")) return ".";
        return " (" + o.get("error").getAsString() + ").";
    }
}
