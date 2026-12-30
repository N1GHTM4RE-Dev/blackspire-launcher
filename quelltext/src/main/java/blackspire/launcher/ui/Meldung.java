package blackspire.launcher.ui;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * Dialoge im Launcher-Design (seit V4): Metallpaneel ohne Windows-Rahmen statt JavaFX-Alert.
 * Frage (blockiert, liefert true bei "Ja"), Hinweis und Fehler (blockieren nicht, optional mit Aktion).
 */
final class Meldung {
    enum Art { INFO, FRAGE, WARNUNG, FEHLER }

    /** Fuer den Vorschau-Modus: zuletzt geoeffnete Meldungen (zum Fotografieren und Schliessen). */
    static final List<Stage> OFFEN = new ArrayList<>();

    private Meldung() { }

    /** Rueckfrage mit zwei Knoepfen. gefahr = Bestaetigen-Knopf rot (z. B. Loeschen). Blockiert bis zur Antwort. */
    static boolean frage(Window owner, String titel, String kopf, String text, String ja, String nein, boolean gefahr) {
        boolean[] result = {false};
        Stage s = build(owner, gefahr ? Art.WARNUNG : Art.FRAGE, titel, kopf, text, ja, nein, gefahr,
                () -> result[0] = true);
        s.showAndWait();
        return result[0];
    }

    /** Hinweis mit "OK" (blockiert nicht). */
    static void info(Window owner, String titel, String kopf, String text) {
        build(owner, Art.INFO, titel, kopf, text, "Verstanden", null, false, null).show();
    }

    /** Fehler mit optionaler Aktion (z. B. "Zum Support"); blockiert nicht. */
    static void fehler(Window owner, String titel, String kopf, String text, String aktion, Runnable onAktion) {
        build(owner, Art.FEHLER, titel, kopf, text, aktion != null ? aktion : "Schließen", aktion != null ? "Schließen" : null,
                false, onAktion).show();
    }

    /**
     * Fehler mit mehreren Aktionen (Crash-Hilfe): jede Aktion ein Knopf links von "Schließen".
     * Aktionen schliessen das Fenster nicht (z. B. "Bericht kopieren").
     */
    static void fehlerMitAktionen(Window owner, String titel, String kopf, String text, java.util.Map<String, Runnable> aktionen) {
        Stage s = build(owner, Art.FEHLER, titel, kopf, text, "Schließen", null, false, null);
        HBox buttons = (HBox) s.getScene().lookup(".dialog-knoepfe");
        int i = 0;
        for (var a : aktionen.entrySet()) {
            Button b = Ui.button(a.getKey(), null, i == 0 ? "primaer" : "sekundaer");
            b.setOnAction(e -> a.getValue().run());
            buttons.getChildren().add(i++, b);
        }
        s.show();
    }

    private static Stage build(Window owner, Art art, String titel, String kopf, String text, String ja, String nein,
                               boolean gefahr, Runnable onJa) {
        Stage s = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) s.initOwner(owner);
        s.initModality(art == Art.FRAGE || art == Art.WARNUNG ? Modality.WINDOW_MODAL : Modality.NONE);
        s.setTitle(titel);

        String icon = switch (art) {
            case FEHLER -> "error";
            case WARNUNG -> "warning";
            case FRAGE -> "help";
            default -> "info";
        };
        String state = art == Art.FEHLER ? "danger" : "active";
        StackPane ic = new StackPane(Ui.icon(icon, state, 34));
        ic.getStyleClass().add("listen-symbol");
        Label t = Ui.label(titel.toUpperCase(java.util.Locale.ROOT), "dialog-titel");
        Label k = Ui.label(kopf, "dialog-kopf");
        k.setWrapText(true);
        VBox head = new VBox(2, t, k);
        HBox top = new HBox(16, ic, head);
        top.setAlignment(Pos.CENTER_LEFT);

        Label body = Ui.label(text, "dialog-text");
        body.setWrapText(true);
        body.setMaxWidth(500);

        HBox buttons = new HBox(10);
        buttons.getStyleClass().add("dialog-knoepfe");
        buttons.setAlignment(Pos.CENTER_RIGHT);
        Button yes = Ui.button(ja, null, gefahr ? "gefahr" : art == Art.FEHLER && onJa == null ? "sekundaer" : "primaer");
        yes.setDefaultButton(true);
        yes.setOnAction(e -> { s.close(); if (onJa != null) onJa.run(); });
        if (nein != null) {
            Button no = Ui.button(nein, null, "sekundaer");
            no.setCancelButton(true);
            no.setOnAction(e -> s.close());
            buttons.getChildren().add(no);
        }
        buttons.getChildren().add(yes);

        VBox box = new VBox(18, top, body, buttons);
        box.getStyleClass().addAll("panel", "dialog", "dialog-" + art.name().toLowerCase(java.util.Locale.ROOT));
        box.setMinWidth(560);
        box.setMaxWidth(600);
        StackPane root = new StackPane(box);
        root.setStyle("-fx-background-color: transparent; -fx-padding: 24;");

        // verschieben mit der Maus
        double[] d = new double[2];
        box.setOnMousePressed(e -> { d[0] = e.getScreenX() - s.getX(); d[1] = e.getScreenY() - s.getY(); });
        box.setOnMouseDragged(e -> { s.setX(e.getScreenX() - d[0]); s.setY(e.getScreenY() - d[1]); });

        Scene sc = new Scene(root);
        sc.setFill(Color.TRANSPARENT);
        sc.getStylesheets().add(Meldung.class.getResource("/blackspire/launcher/launcher.css").toExternalForm());
        sc.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ESCAPE) s.close(); });
        s.setScene(sc);
        s.setOnShown(e -> {
            if (owner != null) {
                s.setX(owner.getX() + (owner.getWidth() - s.getWidth()) / 2);
                s.setY(owner.getY() + (owner.getHeight() - s.getHeight()) / 2);
            }
            yes.requestFocus();
            OFFEN.add(s);
        });
        s.setOnHidden(e -> OFFEN.remove(s));
        return s;
    }
}
