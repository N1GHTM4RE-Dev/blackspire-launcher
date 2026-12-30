package blackspire.launcher.ui;

import blackspire.launcher.core.LauncherPaths;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Screenshot-Galerie (seit 0.15.0, Doku docs/LAUNCHER.md "Screenshots").
 * Zeigt die Bilder aus instances/<instanz>/screenshots (F2 im Spiel), neueste zuerst, wahlweise alle Instanzen.
 * Klick = Grossansicht mit Blaettern (Pfeiltasten), Kopieren, Im Ordner zeigen, In den Papierkorb.
 * Vorschaubilder werden im Hintergrund klein geladen (kein Speicherproblem bei vielen Bildern).
 */
final class ScreenshotSeite {
    record Instanz(String id, String titel) {}
    private record Bild(Path datei, String instanzTitel, long zeit) {}

    private static final Instanz ALLE = new Instanz("", "Alle Instanzen");
    private static final int MAX = 300;

    private final LauncherPaths paths;
    private final Function<String, String> titel;
    private final Consumer<Path> ordnerOeffnen;
    private final Window owner;
    private final ComboBox<Instanz> wahl = new ComboBox<>();
    private final FlowPane grid = new FlowPane(14, 14);
    private final Label info = Ui.label("", "klein");
    private final StackPane wurzel;
    private final VBox seite;
    private List<Bild> bilder = List.of();
    private StackPane lightbox;
    private int aktuell;

    ScreenshotSeite(LauncherPaths paths, Function<String, String> titel, Consumer<Path> ordnerOeffnen, Window owner) {
        this.paths = paths;
        this.titel = titel;
        this.ordnerOeffnen = ordnerOeffnen;
        this.owner = owner;
        wahl.setAccessibleText("Instanz");
        wahl.setConverter(new StringConverter<>() {
            @Override public String toString(Instanz i) { return i == null ? "" : i.titel(); }
            @Override public Instanz fromString(String s) { return null; }
        });
        wahl.setOnAction(e -> laden());
        Button ordner = Ui.button("Ordner öffnen", "folder", "sekundaer");
        ordner.setOnAction(e -> {
            Instanz i = wahl.getValue();
            ordnerOeffnen.accept(i == null || i == ALLE ? paths.root.resolve("instances") : screenshots(i.id()));
        });
        Button neu = Ui.button("Aktualisieren", "refresh", "sekundaer");
        neu.setOnAction(e -> aktualisieren());
        HBox tools = new HBox(12, wahl, info, Ui.spacer(), neu, ordner);
        tools.setAlignment(Pos.CENTER_LEFT);

        grid.setPadding(new Insets(4));
        ScrollPane sp = new ScrollPane(grid);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(sp, Priority.ALWAYS);
        VBox panel = Ui.panel(Ui.panelHead("eye", "Screenshots", "Mit F2 im Spiel aufgenommen – Klick zum Vergrößern."), tools, sp);
        VBox.setVgrow(panel, Priority.ALWAYS);
        seite = new VBox(16, Ui.pageHead("eye", "Screenshots", "Deine Bilder aus allen Spielinstanzen"), panel);
        seite.getStyleClass().add("seite");
        wurzel = new StackPane(seite);
        wurzel.setOnKeyPressed(e -> {
            if (lightbox == null) return;
            if (e.getCode() == KeyCode.ESCAPE) schliessen();
            else if (e.getCode() == KeyCode.RIGHT) blaettern(1);
            else if (e.getCode() == KeyCode.LEFT) blaettern(-1);
        });
    }

    Node node() {
        aktualisieren();
        return wurzel;
    }

    /** Instanzen mit Screenshots neu einlesen; Auswahl bleibt, wenn moeglich. */
    void aktualisieren() {
        Instanz vorher = wahl.getValue();
        List<Instanz> liste = new ArrayList<>();
        liste.add(ALLE);
        Path inst = paths.root.resolve("instances");
        if (Files.isDirectory(inst)) {
            try (Stream<Path> s = Files.list(inst)) {
                s.filter(d -> !dateien(d.resolve("screenshots")).isEmpty()).map(d -> d.getFileName().toString()).sorted()
                        .forEach(id -> liste.add(new Instanz(id, titel.apply(id))));
            } catch (IOException ignored) {
                // ohne Liste weiter
            }
        }
        wahl.setItems(FXCollections.observableArrayList(liste));
        wahl.setValue(vorher != null && liste.contains(vorher) ? vorher : ALLE);
        laden();
    }

    /** Nur zum Vorauswaehlen (z. B. aus dem Menue einer Instanz). */
    void zeige(String instanzId) {
        aktualisieren();
        wahl.getItems().stream().filter(i -> i.id().equals(instanzId)).findFirst().ifPresent(i -> { wahl.setValue(i); laden(); });
    }

    private Path screenshots(String id) {
        return paths.root.resolve("instances").resolve(id).resolve("screenshots");
    }

    private static List<Path> dateien(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return n.endsWith(".png") || n.endsWith(".jpg");
            }).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private void laden() {
        Instanz w = wahl.getValue();
        List<Bild> out = new ArrayList<>();
        for (Instanz i : wahl.getItems()) {
            if (i == ALLE || (w != null && w != ALLE && !w.equals(i))) continue;
            for (Path p : dateien(screenshots(i.id()))) {
                long t;
                try { t = Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { t = 0; }
                out.add(new Bild(p, i.titel(), t));
            }
        }
        out.sort(Comparator.comparingLong(Bild::zeit).reversed());
        bilder = out.size() > MAX ? out.subList(0, MAX) : out;
        info.setText(out.isEmpty() ? "" : out.size() + (out.size() == 1 ? " Bild" : " Bilder") + (out.size() > MAX ? " (die neuesten " + MAX + ")" : ""));
        grid.getChildren().clear();
        if (bilder.isEmpty()) {
            Label leer = Ui.label("Noch keine Screenshots. Im Spiel F2 drücken – die Bilder erscheinen dann hier.", "klein");
            grid.getChildren().add(leer);
            return;
        }
        boolean alle = w == null || w == ALLE;
        for (int i = 0; i < bilder.size(); i++) grid.getChildren().add(kachel(bilder.get(i), i, alle));
    }

    private Node kachel(Bild b, int index, boolean mitInstanz) {
        Image img = new Image(b.datei().toUri().toString(), 320, 180, true, true, true);
        ImageView v = new ImageView(img);
        v.setFitWidth(280);
        v.setFitHeight(158);
        v.setPreserveRatio(true);
        StackPane bild = new StackPane(v);
        bild.setMinSize(280, 158);
        bild.setPrefSize(280, 158);
        bild.getStyleClass().add("galerie-bild");
        Label datum = Ui.label(new SimpleDateFormat("d. MMM yyyy, HH:mm", Locale.GERMANY).format(new Date(b.zeit())), "klein");
        VBox box = new VBox(6, bild, datum);
        if (mitInstanz) box.getChildren().add(Ui.label(b.instanzTitel(), "klein"));
        box.getStyleClass().addAll("galerie-kachel", "klickbar");
        box.setFocusTraversable(true);
        box.setAccessibleText("Screenshot vom " + datum.getText());
        box.setOnMouseClicked(e -> oeffnen(index));
        box.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) oeffnen(index); });
        return box;
    }

    // ---------------------------------------------------------------- Grossansicht

    private void oeffnen(int index) {
        aktuell = index;
        if (lightbox == null) {
            lightbox = new StackPane();
            lightbox.getStyleClass().add("galerie-gross");
            lightbox.setOnMouseClicked(e -> { if (e.getTarget() == lightbox) schliessen(); });
            wurzel.getChildren().add(lightbox);
        }
        zeigeAktuell();
        wurzel.requestFocus();
    }

    private void zeigeAktuell() {
        Bild b = bilder.get(aktuell);
        ImageView v = new ImageView(new Image(b.datei().toUri().toString(), true));
        v.setPreserveRatio(true);
        v.setSmooth(true);
        v.fitWidthProperty().bind(wurzel.widthProperty().subtract(80));
        v.fitHeightProperty().bind(wurzel.heightProperty().subtract(150));

        Label name = Ui.label(b.datei().getFileName().toString() + "  ·  " + b.instanzTitel() + "  ·  " + (aktuell + 1) + " / " + bilder.size(), "wert");
        Button zurueck = new Button();
        zurueck.getStyleClass().add("sekundaer");
        Node links = Ui.glyph("pfeil", 16, javafx.scene.paint.Color.web("#e8eaf1"));
        links.setRotate(180);
        zurueck.setGraphic(links);
        zurueck.setAccessibleText("Vorheriges Bild");
        zurueck.setDisable(aktuell == 0);
        zurueck.setOnAction(e -> blaettern(-1));
        Button weiter = new Button();
        weiter.getStyleClass().add("sekundaer");
        weiter.setGraphic(Ui.glyph("pfeil", 16, javafx.scene.paint.Color.web("#e8eaf1")));
        weiter.setAccessibleText("Nächstes Bild");
        weiter.setDisable(aktuell >= bilder.size() - 1);
        weiter.setOnAction(e -> blaettern(1));
        Button kopieren = Ui.button("Kopieren", "copy", "sekundaer");
        kopieren.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putImage(new Image(b.datei().toUri().toString()));
            cc.putFiles(List.of(b.datei().toFile()));
            Clipboard.getSystemClipboard().setContent(cc);
            kopieren.setText("Kopiert");
        });
        Button ordner = Ui.button("Im Ordner zeigen", "folder", "sekundaer");
        ordner.setOnAction(e -> imOrdnerZeigen(b.datei()));
        Button loeschen = Ui.button("Löschen", "trash", "gefahr");
        loeschen.setOnAction(e -> loeschen(b));
        Button zu = Ui.button("Schließen", "close", "primaer");
        zu.setOnAction(e -> schliessen());
        HBox leiste = new HBox(10, zurueck, weiter, name, Ui.spacer(), kopieren, ordner, loeschen, zu);
        leiste.setAlignment(Pos.CENTER_LEFT);
        leiste.getStyleClass().add("galerie-leiste");
        VBox box = new VBox(14, v, leiste);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(24, 40, 24, 40));
        box.setPickOnBounds(false);
        lightbox.getChildren().setAll(box);
    }

    private void blaettern(int d) {
        int n = aktuell + d;
        if (n < 0 || n >= bilder.size()) return;
        aktuell = n;
        zeigeAktuell();
    }

    private void schliessen() {
        if (lightbox != null) wurzel.getChildren().remove(lightbox);
        lightbox = null;
    }

    private void imOrdnerZeigen(Path datei) {
        try {
            if (System.getProperty("os.name", "").startsWith("Windows")) {
                new ProcessBuilder("explorer.exe", "/select," + datei.toAbsolutePath()).start();
                return;
            }
        } catch (IOException ignored) {
            // dann einfach den Ordner
        }
        ordnerOeffnen.accept(datei.getParent());
    }

    /** In den Papierkorb (wiederherstellbar), nach Rueckfrage. */
    private void loeschen(Bild b) {
        if (!Meldung.frage(owner, "Screenshot löschen", "Diesen Screenshot in den Papierkorb legen?",
                b.datei().getFileName() + "\nDu kannst ihn aus dem Papierkorb wiederherstellen.", "In den Papierkorb", "Abbrechen", true)) return;
        boolean ok = false;
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH)) {
                ok = java.awt.Desktop.getDesktop().moveToTrash(b.datei().toFile());
            }
        } catch (RuntimeException ignored) {
            ok = false;
        }
        if (!ok) {
            Meldung.fehler(owner, "Screenshot löschen", "Papierkorb nicht verfügbar",
                    "Der Screenshot wurde nicht gelöscht. Du kannst ihn im Ordner selbst löschen.", null, null);
            return;
        }
        int war = aktuell;
        schliessen();
        laden();
        if (!bilder.isEmpty()) Platform.runLater(() -> oeffnen(Math.min(war, bilder.size() - 1)));
    }
}
