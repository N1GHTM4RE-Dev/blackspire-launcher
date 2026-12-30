package blackspire.launcher.ui;

import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Bausteine der V3-Oberflaeche (seit 0.13.0): Bilder aus assets/, Icons aus assets/icons/<zustand>/,
 * Paneele, Abschnittskoepfe, Schalter, Chips. Optik in launcher.css; Rahmen-Grafiken (Nine-Slice) aus assets/v3.
 */
final class Ui {
    static final String BASE = "/blackspire/launcher/";
    private static final Map<String, Image> CACHE = new HashMap<>();

    private Ui() {}

    /** Bild aus den Ressourcen (Pfad relativ zu /blackspire/launcher/), zwischengespeichert; null wenn nicht vorhanden. */
    static Image image(String path) {
        return CACHE.computeIfAbsent(path, p -> {
            try (InputStream in = Ui.class.getResourceAsStream(BASE + p)) {
                return in == null ? null : new Image(in);
            } catch (Exception e) {
                return null;
            }
        });
    }

    /** Icon-Bild: state = normal, active, hover, disabled, success oder danger (Rueckfall auf normal). */
    static Image iconImage(String name, String state) {
        Image img = image("assets/icons/" + state + "/" + name + ".png");
        return img != null ? img : image("assets/icons/normal/" + name + ".png");
    }

    static ImageView icon(String name, double size) {
        return icon(name, "normal", size);
    }

    static ImageView icon(String name, String state, double size) {
        ImageView v = new ImageView(iconImage(name, state));
        v.setFitWidth(size);
        v.setFitHeight(size);
        v.setSmooth(true);
        v.setPreserveRatio(true);
        return v;
    }

    /** Bild, das die Flaeche ausfuellt (wie CSS cover), mit abgerundeten Ecken. */
    static StackPane cover(Image img, double w, double h, double radius) {
        ImageView v = new ImageView(img);
        v.setPreserveRatio(false);
        v.setSmooth(true);
        StackPane box = new StackPane(v);
        box.setMinSize(w, h);
        box.setPrefSize(w, h);
        box.setMaxSize(w, h);
        if (img != null) {
            double r = Math.max(w / img.getWidth(), h / img.getHeight());
            double vw = w / r, vh = h / r;
            v.setViewport(new javafx.geometry.Rectangle2D((img.getWidth() - vw) / 2, (img.getHeight() - vh) / 2, vw, vh));
        }
        v.setFitWidth(w);
        v.setFitHeight(h);
        Rectangle clip = new Rectangle(w, h);
        clip.setArcWidth(radius * 2);
        clip.setArcHeight(radius * 2);
        box.setClip(clip);
        box.getStyleClass().add("cover");
        return box;
    }

    /** Bild, das mit der Breite einer Flaeche mitwaechst (Hoehe fest, Ausschnitt mittig/rechts). */
    static StackPane wideCover(Image img, double h, double radius, Pos align) {
        ImageView v = new ImageView(img);
        v.setSmooth(true);
        v.setPreserveRatio(false);
        StackPane box = new StackPane(v);
        box.setMinHeight(h);
        box.setPrefHeight(h);
        box.setMaxHeight(h);
        box.setMinWidth(0);
        Rectangle clip = new Rectangle();
        clip.setArcWidth(radius * 2);
        clip.setArcHeight(radius * 2);
        box.setClip(clip);
        box.layoutBoundsProperty().addListener((o, a, b) -> {
            clip.setWidth(b.getWidth());
            clip.setHeight(b.getHeight());
            Image cur = v.getImage(); // kann spaeter ersetzt werden (z. B. Galeriebild in der Detailansicht)
            if (cur == null || b.getWidth() <= 0) return;
            double r = Math.max(b.getWidth() / cur.getWidth(), b.getHeight() / cur.getHeight());
            double vw = b.getWidth() / r, vh = b.getHeight() / r;
            double x = align.getHpos() == javafx.geometry.HPos.RIGHT ? cur.getWidth() - vw
                    : align.getHpos() == javafx.geometry.HPos.LEFT ? 0 : (cur.getWidth() - vw) / 2;
            v.setViewport(new javafx.geometry.Rectangle2D(x, (cur.getHeight() - vh) / 2, vw, vh));
            v.setFitWidth(b.getWidth());
            v.setFitHeight(b.getHeight());
        });
        return box;
    }

    static Label label(String text, String... styles) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styles);
        return l;
    }

    static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        VBox.setVgrow(r, Priority.ALWAYS);
        return r;
    }

    /** Paneel mit V3-Rahmen. */
    static VBox panel(Node... children) {
        VBox v = new VBox(10, children);
        v.getStyleClass().add("panel");
        return v;
    }

    /** Kopf eines Paneels: Icon, Titel, optional Untertitel und rechts weitere Knoten. */
    static HBox panelHead(String icon, String title, String sub, Node... right) {
        VBox text = new VBox(1, label(title, "panel-titel"));
        if (sub != null) text.getChildren().add(label(sub, "panel-unter"));
        HBox h = new HBox(14, icon(icon, "active", 30), text, spacer());
        h.getChildren().addAll(right);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("panel-kopf");
        return h;
    }

    /** Seitenkopf mit grossem Icon, Titel in der Hausschrift und Untertitel. */
    static HBox pageHead(String icon, String title, String sub) {
        Node t = Hausschrift.get().render(title, 50, Color.web("#f4f5fa"));
        t.setEffect(new javafx.scene.effect.DropShadow(12, Color.rgb(0, 0, 0, 0.8)));
        Label s = label(sub, "seite-unter");
        VBox text = new VBox(2, t, s);
        ImageView ic = icon(icon, "active", 60);
        ic.setEffect(new javafx.scene.effect.DropShadow(14, Color.rgb(160, 110, 255, 0.55)));
        HBox h = new HBox(22, ic, text);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("seite-kopf");
        return h;
    }

    /** Gefuellte Zeichen wie in den Vorlagen (Abspielen-Dreieck, Pfeil nach rechts), die es als Icon nur umrandet gibt. */
    static Node glyph(String name, double size, Color color) {
        javafx.scene.shape.SVGPath p = new javafx.scene.shape.SVGPath();
        switch (name) {
            case "play" -> p.setContent("M3 1.5 L14 8 L3 14.5 Z");
            case "pfeil" -> p.setContent("M1 7 H12.5 L8.5 3 L9.9 1.6 L16.3 8 L9.9 14.4 L8.5 13 L12.5 9 H1 Z");
            case "stern" -> p.setContent("M8 0.8 L10.1 5.6 L15.3 6.1 L11.4 9.6 L12.5 14.8 L8 12.1 L3.5 14.8 L4.6 9.6 L0.7 6.1 L5.9 5.6 Z");
            default -> p.setContent("M0 0 H16 V16 H0 Z");
        }
        p.setFill(color);
        double sc = size / 16.0;
        p.setScaleX(sc);
        p.setScaleY(sc);
        StackPane box = new StackPane(new javafx.scene.Group(p));
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        return box;
    }

    static boolean isGlyph(String icon) {
        return "play".equals(icon) || "pfeil".equals(icon);
    }

    static Button button(String text, String icon, String... styles) {
        Button b = new Button(text);
        if (icon != null) b.setGraphic(isGlyph(icon) ? glyph(icon, 15, Color.WHITE) : icon(icon, 18));
        b.getStyleClass().addAll(styles);
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    /** Quadratischer Icon-Knopf (Text nur fuer Bedienhilfen und Tooltip). */
    static Button iconButton(String icon, String text) {
        Button b = new Button();
        b.setGraphic(isGlyph(icon) ? glyph(icon, 15, Color.WHITE) : icon(icon, 18));
        b.getStyleClass().add("icon-knopf");
        b.setAccessibleText(text);
        b.setTooltip(new Tooltip(text));
        return b;
    }

    /** Schalter (CheckBox mit Schalter-Optik). */
    static CheckBox toggle(String accessible) {
        CheckBox c = new CheckBox();
        c.getStyleClass().add("schalter");
        c.setAccessibleText(accessible);
        return c;
    }

    /** Kleine Markierung, z. B. Versionsnummer oder Status. */
    static Label chip(String text, String... styles) {
        Label l = label(text, "chip");
        l.getStyleClass().addAll(styles);
        return l;
    }

    /** Runde Zahl-Markierung (Benachrichtigungen, Downloads). */
    static Label badge(ObservableValue<? extends Number> count) {
        Label l = label("", "badge");
        Runnable upd = () -> {
            int n = count.getValue() == null ? 0 : count.getValue().intValue();
            l.setText(String.valueOf(n));
            l.setVisible(n > 0);
            l.setManaged(n > 0);
        };
        count.addListener((o, a, b) -> upd.run());
        upd.run();
        return l;
    }

    static void setShown(Node n, boolean shown) {
        n.setVisible(shown);
        n.setManaged(shown);
    }

    static Insets pad(double v) {
        return new Insets(v);
    }
}
