package blackspire.launcher.core;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Anmeldezustand des Launchers. Ein Spiel startet nur mit einem Konto, das hier nach erfolgreicher
 * Microsoft-Anmeldung und Besitzpruefung entstanden ist. Das Minecraft-Token liegt nur im Speicher;
 * das Microsoft-Refresh-Token verschluesselt in {@link KontoSpeicher}.
 */
public final class Konto {
    /** Minecraft-Token rechtzeitig vor Ablauf erneuern. */
    private static final long ERNEUERN_VOR_MS = 60 * 60 * 1000L;

    private final KontoSpeicher speicher;
    private volatile String refreshToken;
    private volatile MicrosoftAuth.Session session;

    public Konto(LauncherPaths paths) {
        this.speicher = new KontoSpeicher(paths);
    }

    /** Angemeldetes Konto oder null. */
    public Account aktuell() {
        MicrosoftAuth.Session s = session;
        return s == null ? null : Account.verified(s);
    }

    public boolean angemeldet() { return session != null; }

    public boolean gespeichert() { return speicher.vorhanden(); }

    /** Stille Anmeldung mit dem gespeicherten Refresh-Token. Liefert null, wenn keins gespeichert ist. */
    public synchronized Account wiederherstellen(Consumer<String> step) throws IOException {
        String rt = speicher.laden();
        if (rt == null) return null;
        step.accept("Microsoft-Anmeldung wird erneuert ...");
        MicrosoftAuth.MsTokens t;
        try {
            t = MicrosoftAuth.refresh(rt);
        } catch (MicrosoftAuth.AbgelaufenException e) {
            // abgelaufen oder widerrufen: gespeicherte Anmeldung verwerfen (bei Netzfehlern bleibt sie)
            speicher.loeschen();
            throw e;
        }
        return abschliessen(t, true, step);
    }

    /** Schritt 1 der Anmeldung: Code von Microsoft holen (wird im Launcher angezeigt). */
    public MicrosoftAuth.DeviceCode anmeldungStarten() throws IOException {
        return MicrosoftAuth.requestDeviceCode();
    }

    /** Schritt 2: warten, bis der Spieler sich bei Microsoft angemeldet hat, dann Xbox/Minecraft/Besitz. */
    public synchronized Account anmeldungAbschliessen(MicrosoftAuth.DeviceCode code, boolean merken, BooleanSupplier abgebrochen,
                                                      Consumer<String> step) throws IOException, InterruptedException {
        step.accept("Warte auf die Anmeldung bei Microsoft ...");
        MicrosoftAuth.MsTokens t = MicrosoftAuth.awaitDeviceLogin(code, abgebrochen);
        return abschliessen(t, merken, step);
    }

    private Account abschliessen(MicrosoftAuth.MsTokens t, boolean merken, Consumer<String> step) throws IOException {
        MicrosoftAuth.Session s = MicrosoftAuth.minecraftLogin(t.accessToken(), step);
        session = s;
        if (t.refreshToken() != null) refreshToken = t.refreshToken();
        if (merken) speicher.speichern(refreshToken);
        else speicher.loeschen();
        return Account.verified(s);
    }

    /**
     * Konto fuer einen Spielstart: erneuert das Minecraft-Token, wenn es bald ablaeuft.
     * Ohne gueltige Anmeldung gibt es eine Ausnahme – es wird nie ohne Konto gestartet.
     */
    public synchronized Account fuerSpielstart(Consumer<String> step) throws IOException {
        MicrosoftAuth.Session s = session;
        if (s == null) throw new MicrosoftAuth.AuthException("Bitte zuerst mit deinem Microsoft-Konto anmelden.");
        if (System.currentTimeMillis() < s.expiresAtMs() - ERNEUERN_VOR_MS) return Account.verified(s);
        String rt = refreshToken != null ? refreshToken : speicher.laden();
        if (rt == null) {
            session = null;
            throw new MicrosoftAuth.AuthException("Die Anmeldung ist abgelaufen. Bitte neu mit Microsoft anmelden.");
        }
        step.accept("Microsoft-Anmeldung wird erneuert ...");
        MicrosoftAuth.MsTokens t;
        try {
            t = MicrosoftAuth.refresh(rt);
        } catch (MicrosoftAuth.AbgelaufenException e) {
            abmelden();
            throw e;
        }
        return abschliessen(t, speicher.vorhanden(), step);
    }

    /** Abmelden: Sitzung verwerfen und gespeicherte Anmeldung loeschen. */
    public synchronized void abmelden() {
        session = null;
        refreshToken = null;
        speicher.loeschen();
    }
}
