package blackspire.launcher.ui;

import blackspire.launcher.core.Progress;
import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.concurrent.LinkedBlockingDeque;
import java.util.function.Consumer;

/**
 * Warteschlange fuer Hintergrundarbeit (seit 0.13.0, Seite "Downloads"): Installationen, Updates, Spielvorbereitung.
 * Es laeuft immer genau ein Vorgang; wartende lassen sich verschieben oder entfernen. Fortschritt, Abschnitt und
 * Laufzeit kommen echt aus {@link Progress} (der Launcher zaehlt Dateien, nicht Bytes). Abbrechen (seit 0.13.0):
 * der Arbeiter-Thread wird unterbrochen (laufende Downloads brechen ab) und der naechste Fortschrittsaufruf wirft;
 * halbe Dateien bleiben als .part liegen und werden beim naechsten Mal ueberschrieben. Pausieren gibt es nicht.
 */
final class Aufgaben {
    enum Zustand { WARTET, LAEUFT, FERTIG, FEHLER, ABGEBROCHEN }

    /** Wird aus einem Fortschrittsaufruf geworfen, wenn der Vorgang abgebrochen wurde. */
    static final class Abgebrochen extends RuntimeException {
        Abgebrochen() { super("Abgebrochen"); }
    }

    interface Arbeit { void run(Progress ui) throws Exception; }

    /** Ein Vorgang; alle Properties werden nur im JavaFX-Thread geaendert. */
    static final class Aufgabe {
        final String title;
        final String icon;
        final Arbeit arbeit;
        final Runnable after;
        final ObjectProperty<Zustand> zustand = new SimpleObjectProperty<>(Zustand.WARTET);
        final StringProperty step = new SimpleStringProperty("Wartet ...");
        final DoubleProperty progress = new SimpleDoubleProperty(0);
        final LongProperty done = new SimpleLongProperty(0);
        final LongProperty total = new SimpleLongProperty(0);
        final StringProperty message = new SimpleStringProperty("");
        long started, ended;
        volatile boolean cancelled;
        /** Dateien pro Sekunde, gemessen ueber die letzten Sekunden. */
        final DoubleProperty rate = new SimpleDoubleProperty(0);
        private long lastDone, lastTime;

        Aufgabe(String title, String icon, Arbeit arbeit, Runnable after) {
            this.title = title;
            this.icon = icon;
            this.arbeit = arbeit;
            this.after = after;
        }

        /** Verstrichene Zeit in ms. */
        long elapsed() {
            if (started == 0) return 0;
            return (ended > 0 ? ended : System.currentTimeMillis()) - started;
        }

        /** Geschaetzte Restzeit in ms (nur im laufenden Abschnitt mit bekannter Gesamtzahl), sonst -1. */
        long remaining() {
            if (rate.get() <= 0 || total.get() <= 0) return -1;
            return (long) ((total.get() - done.get()) / rate.get() * 1000);
        }
    }

    private final ObservableList<Aufgabe> queue = FXCollections.observableArrayList();
    private final ObservableList<Aufgabe> history = FXCollections.observableArrayList();
    private final ObjectProperty<Aufgabe> current = new SimpleObjectProperty<>();
    private final IntegerProperty active = new SimpleIntegerProperty();
    private final IntegerProperty failed = new SimpleIntegerProperty();
    private final LinkedBlockingDeque<Aufgabe> work = new LinkedBlockingDeque<>();
    private final Consumer<String> log;
    private final Thread worker;

    Aufgaben(Consumer<String> log) {
        this.log = log;
        worker = new Thread(this::loop, "vorgaenge");
        worker.setDaemon(true);
        worker.start();
    }

    /** Wartende Vorgaenge (ohne den laufenden). */
    ObservableList<Aufgabe> queue() { return queue; }
    /** Abgeschlossene und fehlgeschlagene Vorgaenge dieser Sitzung, neueste zuerst. */
    ObservableList<Aufgabe> history() { return history; }
    ObjectProperty<Aufgabe> current() { return current; }
    /** Laufend + wartend. */
    IntegerProperty active() { return active; }
    IntegerProperty failed() { return failed; }

    Aufgabe submit(String title, String icon, Arbeit arbeit, Runnable after) {
        Aufgabe a = new Aufgabe(title, icon, arbeit, after);
        queue.add(a);
        work.add(a);
        recount();
        log.accept("Vorgang eingereiht: " + title);
        return a;
    }

    /** Wartenden Vorgang entfernen (der laufende laesst sich nicht abbrechen). */
    boolean remove(Aufgabe a) {
        if (a.zustand.get() != Zustand.WARTET) return false;
        if (!work.remove(a)) return false; // schon vom Arbeiter uebernommen
        queue.remove(a);
        recount();
        log.accept("Vorgang entfernt: " + a.title);
        return true;
    }

    /** Wartenden Vorgang entfernen oder den laufenden abbrechen. */
    void cancel(Aufgabe a) {
        if (a.zustand.get() == Zustand.WARTET) { remove(a); return; }
        if (a.zustand.get() != Zustand.LAEUFT || a.cancelled) return;
        a.cancelled = true;
        a.step.set("Wird abgebrochen ...");
        log.accept("Vorgang wird abgebrochen: " + a.title);
        worker.interrupt();
    }

    void clearQueue() {
        for (Aufgabe a : queue.toArray(new Aufgabe[0])) remove(a);
    }

    /** Wartenden Vorgang um delta Plaetze verschieben. */
    void move(Aufgabe a, int delta) {
        int i = queue.indexOf(a);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= queue.size()) return;
        synchronized (work) {
            queue.remove(i);
            queue.add(j, a);
            work.clear();
            work.addAll(queue);
        }
    }

    private void recount() {
        active.set(queue.size() + (current.get() != null ? 1 : 0));
    }

    private void loop() {
        while (true) {
            Aufgabe a;
            try {
                a = work.take();
            } catch (InterruptedException e) {
                continue; // verspaeteter Abbruch-Impuls, nichts zu tun
            }
            Aufgabe fa = a;
            Platform.runLater(() -> {
                queue.remove(fa);
                current.set(fa);
                fa.started = System.currentTimeMillis();
                fa.lastTime = fa.started;
                fa.zustand.set(Zustand.LAEUFT);
                fa.step.set("Startet ...");
                fa.progress.set(-1);
                recount();
            });
            Progress ui = new Progress() {
                private void check() { if (fa.cancelled) throw new Abgebrochen(); }
                @Override public void step(String text) {
                    check();
                    Platform.runLater(() -> { fa.step.set(text); fa.progress.set(-1); fa.done.set(0); fa.total.set(0);
                        fa.lastDone = 0; fa.lastTime = System.currentTimeMillis(); fa.rate.set(0); });
                }
                @Override public void progress(long d, long t) {
                    check();
                    Platform.runLater(() -> {
                        fa.done.set(d);
                        fa.total.set(t);
                        fa.progress.set(t <= 0 ? 1 : (double) d / t);
                        long now = System.currentTimeMillis();
                        if (now - fa.lastTime >= 700) {
                            double r = (d - fa.lastDone) * 1000.0 / (now - fa.lastTime);
                            fa.rate.set(fa.rate.get() <= 0 ? r : fa.rate.get() * 0.6 + r * 0.4);
                            fa.lastDone = d;
                            fa.lastTime = now;
                        }
                    });
                }
                @Override public void log(String line) { if (!line.startsWith("  [forge]")) log.accept(line); }
            };
            String msg;
            boolean ok;
            try {
                a.arbeit.run(ui);
                ok = true;
                msg = "fertig";
            } catch (Exception ex) {
                ok = false;
                msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            }
            Thread.interrupted(); // Abbruch-Impuls nicht in den naechsten Vorgang mitnehmen
            boolean abgebrochen = a.cancelled && !ok;
            if (abgebrochen) msg = "abgebrochen";
            boolean fok = ok;
            String fmsg = msg;
            Platform.runLater(() -> {
                fa.ended = System.currentTimeMillis();
                fa.zustand.set(fok ? Zustand.FERTIG : abgebrochen ? Zustand.ABGEBROCHEN : Zustand.FEHLER);
                fa.message.set(fmsg);
                fa.step.set(fok ? "Abgeschlossen" : abgebrochen ? "Abgebrochen" : "Fehler: " + fmsg);
                fa.progress.set(fok ? 1 : 0);
                if (!fok && !abgebrochen) failed.set(failed.get() + 1);
                history.add(0, fa);
                current.set(null);
                recount();
                log.accept(fa.title + (fok ? ": fertig." : abgebrochen ? ": abgebrochen." : " fehlgeschlagen: " + fmsg));
                if (fa.after != null) fa.after.run();
            });
        }
    }
}
