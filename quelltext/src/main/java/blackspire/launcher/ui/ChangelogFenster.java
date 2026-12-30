package blackspire.launcher.ui;

import blackspire.launcher.core.Neuigkeiten;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Neuigkeiten und Community-Changelogs komplett lesen (seit 0.15.1, Doku docs/LAUNCHER.md "Changelog").
 * Text-Format in neuigkeiten.json: Zeilen mit "## " = Zwischenueberschrift, "- " = Punkt, sonst Absatz; **fett** wird entfernt.
 */
final class ChangelogFenster {
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private ChangelogFenster() { }

    static void zeigen(Window owner, String titel, List<Neuigkeiten.Eintrag> eintraege, Consumer<String> linkOeffnen) {
        Stage s = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) s.initOwner(owner);
        s.setTitle(titel);

        StackPane ic = new StackPane(Ui.icon("info", "active", 34));
        ic.getStyleClass().add("listen-symbol");
        boolean einzeln = eintraege.size() == 1;
        Label t = Ui.label(einzeln ? "NEUIGKEITEN" : "BLACKSPIRE STUDIOS", "dialog-titel");
        Label k = Ui.label(titel, "dialog-kopf");
        HBox top = new HBox(16, ic, new VBox(2, t, k));
        top.setAlignment(Pos.CENTER_LEFT);

        VBox inhalt = new VBox(22);
        for (Neuigkeiten.Eintrag e : eintraege) inhalt.getChildren().add(eintrag(e, !einzeln, linkOeffnen));
        if (eintraege.isEmpty()) inhalt.getChildren().add(Ui.label("Gerade keine Neuigkeiten.", "dialog-text"));
        inhalt.setPadding(new Insets(0, 14, 0, 0));
        ScrollPane sp = new ScrollPane(inhalt);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(sp, Priority.ALWAYS);

        Button zu = Ui.button("Schließen", null, "primaer");
        zu.setDefaultButton(true);
        zu.setOnAction(e -> s.close());
        HBox knoepfe = new HBox(10, zu);
        knoepfe.getStyleClass().add("dialog-knoepfe");
        knoepfe.setAlignment(Pos.CENTER_RIGHT);

        VBox box = new VBox(18, top, sp, knoepfe);
        box.getStyleClass().addAll("panel", "dialog", "dialog-info");
        box.setPrefWidth(760);
        double hoehe = owner != null ? owner.getHeight() * 0.82 : 760;
        box.setMaxHeight(hoehe);
        box.setPrefHeight(Math.min(hoehe, 140 + 60.0 * eintraege.size() + inhaltZeilen(eintraege) * 26));
        StackPane root = new StackPane(box);
        root.setStyle("-fx-background-color: transparent; -fx-padding: 24;");

        double[] d = new double[2];
        top.setOnMousePressed(e -> { d[0] = e.getScreenX() - s.getX(); d[1] = e.getScreenY() - s.getY(); });
        top.setOnMouseDragged(e -> { s.setX(e.getScreenX() - d[0]); s.setY(e.getScreenY() - d[1]); });

        Scene sc = new Scene(root);
        sc.setFill(Color.TRANSPARENT);
        sc.getStylesheets().add(ChangelogFenster.class.getResource("/blackspire/launcher/launcher.css").toExternalForm());
        sc.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ESCAPE) s.close(); });
        s.setScene(sc);
        s.setOnShown(e -> {
            if (owner != null) {
                s.setX(owner.getX() + (owner.getWidth() - s.getWidth()) / 2);
                s.setY(owner.getY() + (owner.getHeight() - s.getHeight()) / 2);
            }
            zu.requestFocus();
            Meldung.OFFEN.add(s);
        });
        s.setOnHidden(e -> Meldung.OFFEN.remove(s));
        s.show();
    }

    private static int inhaltZeilen(List<Neuigkeiten.Eintrag> list) {
        int n = 0;
        for (Neuigkeiten.Eintrag e : list) n += e.text().split("\\R").length + 1;
        return n;
    }

    /** Fliesstext mit **fett**. */
    private static TextFlow fliesstext(String zeile) {
        TextFlow f = new TextFlow();
        String[] teile = zeile.split("\\*\\*", -1);
        for (int i = 0; i < teile.length; i++) {
            if (teile[i].isEmpty()) continue;
            Text t = new Text(teile[i]);
            t.getStyleClass().add(i % 2 == 1 ? "changelog-fett" : "changelog-text");
            f.getChildren().add(t);
        }
        f.setLineSpacing(2);
        return f;
    }

    private static Node eintrag(Neuigkeiten.Eintrag e, boolean mitTitel, Consumer<String> linkOeffnen) {
        String bereich = switch (e.bereich()) {
            case "launcher" -> "BLACKSPIRE LAUNCHER";
            case "arcane" -> "BLACKSPIRE ARCANE";
            case "tech" -> "BLACKSPIRE TECH";
            case "mods" -> "BLACKSPIRE MODS";
            default -> "BLACKSPIRE STUDIOS";
        };
        String wann = e.zeitMs() > 0 ? " · " + Instant.ofEpochMilli(e.zeitMs()).atZone(ZoneId.systemDefault()).format(DATUM) : "";
        Label tag = Ui.label(bereich + wann, "changelog-bereich");
        Label titel = Ui.label(e.titel(), "changelog-titel");
        titel.setWrapText(true);
        VBox v = mitTitel ? new VBox(8, tag, titel) : new VBox(8, tag);
        for (String zeile : e.text().split("\\R")) {
            String z = zeile.trim();
            if (z.isEmpty()) continue;
            String rein = Neuigkeiten.ohneZeichen(z);
            String fett = z.replaceFirst("^([-•*])\\s+", "").trim();
            if (z.startsWith("#")) {
                Label h = Ui.label(rein, "changelog-ueberschrift");
                h.setWrapText(true);
                VBox.setMargin(h, new Insets(6, 0, 0, 0));
                v.getChildren().add(h);
            } else if (z.startsWith("- ") || z.startsWith("• ") || z.startsWith("* ")) {
                Label p = Ui.label("•", "changelog-punkt");
                p.setMinWidth(14);
                TextFlow txt = fliesstext(fett);
                HBox.setHgrow(txt, Priority.ALWAYS);
                HBox row = new HBox(6, p, txt);
                row.setAlignment(Pos.TOP_LEFT);
                v.getChildren().add(row);
            } else {
                v.getChildren().add(fliesstext(z));
            }
        }
        if (e.link() != null) {
            Button mehr = Ui.button("Mehr dazu", "external", "sekundaer");
            mehr.setOnAction(a -> linkOeffnen.accept(e.link()));
            VBox.setMargin(mehr, new Insets(4, 0, 0, 0));
            v.getChildren().add(mehr);
        }
        v.getStyleClass().add("changelog-eintrag");
        return v;
    }
}
