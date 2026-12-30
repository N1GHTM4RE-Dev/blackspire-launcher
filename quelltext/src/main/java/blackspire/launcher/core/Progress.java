package blackspire.launcher.core;

/** Rueckmeldung an Fenster oder Konsole. */
public interface Progress {
    /** Neuer Abschnitt, z. B. "Assets laden". */
    void step(String text);

    /** Fortschritt innerhalb des Abschnitts. */
    void progress(long done, long total);

    /** Eine Logzeile (auch Ausgabe des Spiels). */
    void log(String line);

    Progress CONSOLE = new Progress() {
        private int lastPercent = -1;

        @Override public void step(String text) { lastPercent = -1; System.out.println("== " + text); }

        @Override public void progress(long done, long total) {
            int p = total <= 0 ? 100 : (int) (done * 100 / total);
            if (p / 10 != lastPercent / 10) { lastPercent = p; System.out.println("   " + p + " % (" + done + "/" + total + ")"); }
        }

        @Override public void log(String line) { System.out.println(line); }
    };
}
