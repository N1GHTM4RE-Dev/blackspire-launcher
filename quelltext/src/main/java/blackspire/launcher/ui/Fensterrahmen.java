package blackspire.launcher.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * Eigener Fensterrahmen (seit 0.13.0, Fenster ohne Windows-Rahmen): Ziehen am Kopf, Doppelklick = maximieren,
 * Groesse an den Raendern aendern, Knoepfe Minimieren / Maximieren / Schliessen. Maximieren nutzt den
 * Arbeitsbereich des Bildschirms (Taskleiste bleibt sichtbar).
 */
final class Fensterrahmen {
    private static final double RAND = 6;
    private final Stage stage;
    private Rectangle2D before;
    private double dx, dy;
    private Cursor resize = Cursor.DEFAULT;
    private double startX, startY, startW, startH, startSX, startSY;

    Fensterrahmen(Stage stage) {
        this.stage = stage;
    }

    /** Knoepfe oben rechts. */
    HBox buttons() {
        Button min = Ui.iconButton("minimize", "Minimieren");
        Button max = Ui.iconButton("maximize", "Maximieren");
        Button close = Ui.iconButton("close", "Schließen");
        for (Button b : new Button[]{min, max, close}) b.getStyleClass().add("fenster-knopf");
        close.getStyleClass().add("schliessen");
        min.setOnAction(e -> stage.setIconified(true));
        max.setOnAction(e -> toggleMaximize());
        close.setOnAction(e -> stage.close());
        HBox h = new HBox(2, min, max, close);
        h.getStyleClass().add("fenster-knoepfe");
        return h;
    }

    /** Macht den Knoten zum Zieh-Bereich (Kopfzeile). */
    void dragArea(Node n) {
        n.addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            dx = e.getScreenX() - stage.getX();
            dy = e.getScreenY() - stage.getY();
        });
        n.addEventHandler(MouseEvent.MOUSE_DRAGGED, e -> {
            if (resize != Cursor.DEFAULT || !e.isPrimaryButtonDown()) return;
            if (before != null) {
                // aus dem maximierten Zustand herausziehen: alte Groesse, Maus bleibt anteilig an derselben Stelle
                double ratio = dx / stage.getWidth();
                stage.setWidth(before.getWidth());
                stage.setHeight(before.getHeight());
                dx = before.getWidth() * ratio;
                before = null;
            }
            stage.setX(e.getScreenX() - dx);
            stage.setY(e.getScreenY() - dy);
        });
        n.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && e.getTarget() == n) toggleMaximize();
        });
    }

    void toggleMaximize() {
        if (before != null) {
            stage.setX(before.getMinX());
            stage.setY(before.getMinY());
            stage.setWidth(before.getWidth());
            stage.setHeight(before.getHeight());
            before = null;
            return;
        }
        before = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        Rectangle2D vb = screen().getVisualBounds();
        stage.setX(vb.getMinX());
        stage.setY(vb.getMinY());
        stage.setWidth(vb.getWidth());
        stage.setHeight(vb.getHeight());
    }

    boolean maximized() {
        return before != null;
    }

    private Screen screen() {
        var list = Screen.getScreensForRectangle(stage.getX() + stage.getWidth() / 2, stage.getY() + stage.getHeight() / 2, 1, 1);
        return list.isEmpty() ? Screen.getPrimary() : list.get(0);
    }

    /** Groesse an den Fensterraendern aendern. */
    void resizable(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, e -> {
            if (before != null) { scene.setCursor(Cursor.DEFAULT); resize = Cursor.DEFAULT; return; }
            double x = e.getSceneX(), y = e.getSceneY(), w = scene.getWidth(), h = scene.getHeight();
            boolean l = x < RAND, r = x > w - RAND, t = y < RAND, b = y > h - RAND;
            resize = t && l ? Cursor.NW_RESIZE : t && r ? Cursor.NE_RESIZE : b && l ? Cursor.SW_RESIZE
                    : b && r ? Cursor.SE_RESIZE : l ? Cursor.W_RESIZE : r ? Cursor.E_RESIZE
                    : t ? Cursor.N_RESIZE : b ? Cursor.S_RESIZE : Cursor.DEFAULT;
            scene.setCursor(resize);
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (resize == Cursor.DEFAULT) return;
            startX = stage.getX(); startY = stage.getY(); startW = stage.getWidth(); startH = stage.getHeight();
            startSX = e.getScreenX(); startSY = e.getScreenY();
            e.consume();
        });
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (resize == Cursor.DEFAULT) return;
            double mx = e.getScreenX() - startSX, my = e.getScreenY() - startSY;
            double minW = stage.getMinWidth(), minH = stage.getMinHeight();
            if (resize == Cursor.E_RESIZE || resize == Cursor.NE_RESIZE || resize == Cursor.SE_RESIZE)
                stage.setWidth(Math.max(minW, startW + mx));
            if (resize == Cursor.S_RESIZE || resize == Cursor.SW_RESIZE || resize == Cursor.SE_RESIZE)
                stage.setHeight(Math.max(minH, startH + my));
            if (resize == Cursor.W_RESIZE || resize == Cursor.NW_RESIZE || resize == Cursor.SW_RESIZE) {
                double w = Math.max(minW, startW - mx);
                stage.setX(startX + startW - w);
                stage.setWidth(w);
            }
            if (resize == Cursor.N_RESIZE || resize == Cursor.NW_RESIZE || resize == Cursor.NE_RESIZE) {
                double h = Math.max(minH, startH - my);
                stage.setY(startY + startH - h);
                stage.setHeight(h);
            }
            e.consume();
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            if (resize != Cursor.DEFAULT) e.consume();
        });
    }
}
