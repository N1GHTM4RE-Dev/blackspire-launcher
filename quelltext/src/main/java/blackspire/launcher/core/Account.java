package blackspire.launcher.core;

/**
 * Angemeldetes Spielerkonto. Entsteht ausschliesslich ueber {@link Konto} nach erfolgreicher Microsoft-Anmeldung
 * mit Besitzpruefung von Minecraft: Java Edition. Offline- oder frei gewaehlte Namen gibt es nicht.
 */
public record Account(String name, String uuid, String accessToken, String userType, String xuid) {

    static Account verified(MicrosoftAuth.Session s) {
        return new Account(s.name(), s.uuid(), s.minecraftToken(), "msa", s.xuid() == null ? "" : s.xuid());
    }

    /** Fuer Protokolle: nie das Token ausgeben. */
    @Override public String toString() { return "Account[" + name + "]"; }
}
