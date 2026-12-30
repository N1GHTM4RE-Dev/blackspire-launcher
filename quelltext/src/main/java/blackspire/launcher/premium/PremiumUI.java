package blackspire.launcher.premium;
import javafx.animation.*;
import javafx.beans.value.ObservableDoubleValue;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import java.util.Objects;
public final class PremiumUI {
 private PremiumUI() {}
 public static void install(Scene scene) { String css=Objects.requireNonNull(PremiumUI.class.getResource("/blackspire/launcher/ultimate-v5.css")).toExternalForm(); if(!scene.getStylesheets().contains(css)) scene.getStylesheets().add(css); }
 public static Button action(String text, Runnable run, boolean primary) { Button b=new Button(text); b.getStyleClass().add(primary?"bs-primary":"bs-secondary"); b.setOnAction(e->run.run()); return b; }
 public static VBox panel(String title, Node... nodes) { VBox v=new VBox(12); v.getStyleClass().add("bs-panel"); Label l=new Label(title); l.getStyleClass().add("bs-heading"); v.getChildren().add(l); v.getChildren().addAll(nodes); return v; }
 public static ProgressBar progress(ObservableDoubleValue value) { ProgressBar p=new ProgressBar(); p.getStyleClass().add("bs-progress"); p.setMaxWidth(Double.MAX_VALUE); p.progressProperty().bind(value); return p; }
 public static BorderPane shell(Node header, Node navigation, Node content, Node status) { BorderPane p=new BorderPane(); p.getStyleClass().add("bs-shell"); p.setTop(header); p.setLeft(navigation); p.setBottom(status); ScrollPane scroll=new ScrollPane(content); scroll.setFitToWidth(true); scroll.getStyleClass().add("bs-scroll"); p.setCenter(scroll); return p; }
 public static void reveal(Node node, boolean reducedMotion) { if(reducedMotion){node.setOpacity(1);return;} FadeTransition f=new FadeTransition(Duration.millis(180),node); f.setFromValue(0); f.setToValue(1); f.play(); }
 public static Label status(String text, String state) { Label l=new Label(text); l.getStyleClass().add("bs-status"); if(java.util.Set.of("ok","warning","error","neutral").contains(state)) l.getStyleClass().add("bs-"+state); return l; }
 public static VBox empty(String title,String detail,Button action) { VBox v=panel(title,new Label(detail)); if(action!=null)v.getChildren().add(action); v.setAlignment(Pos.CENTER); return v; }
}
