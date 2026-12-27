package local.httpfx;

import java.util.*;
import java.util.regex.Pattern;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.*;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.StyleSpansBuilder;

final class Views {
  static <T extends Node> T style(T n, String... names) {
    n.getStyleClass().addAll(names);
    return n;
  }

  static Label text(String value, String... styles) {
    return style(new Label(value), styles);
  }

  static Region space() {
    var r = new Region();
    HBox.setHgrow(r, Priority.ALWAYS);
    return r;
  }

  static HBox row(String css, Node... children) {
    var h = style(new HBox(9, children), css);
    h.setAlignment(Pos.CENTER_LEFT);
    return h;
  }

  static SVGPath icon(String id) {
    var s = new SVGPath();
    s.setStrokeLineCap(StrokeLineCap.ROUND);
    s.setStrokeLineJoin(StrokeLineJoin.ROUND);
    s.setContent(
        switch (id) {
          case "terminal" -> "M2 3L7 8L2 13M9 13H15";
          case "folder" -> "M1 13V3Q1 2 2 2H6L8 4H14V6 M1 13L3 7H16L14 14H1Z";
          case "file" -> "M9 1H3V15H14V6L9 1V6H14M7 8L5 10L7 12M10 8L12 10L10 12";
          case "new" -> "M8 2V14M2 8H14";
          case "search" -> "M11 6A5 5 0 1 1 1 6A5 5 0 1 1 11 6M10 10L15 15";
          case "refresh" -> "M15 2V7H10M14 6A6 6 0 1 0 14 10";
          case "settings" ->
              "M1 4H5M9 4H15M1 12H9M13 12H15M9 4A2 2 0 1 1 5 4A2 2 0 1 1 9 4M13 12A2 2 0 1 1 9 12A2"
                  + " 2 0 1 1 13 12";
          case "globe" -> "M15 8A7 7 0 1 1 1 8A7 7 0 1 1 15 8M1 8H15M8 1Q2 8 8 15Q14 8 8 1";
          case "save" -> "M2 1H11L15 5V15H1V1ZM5 1V6H11V1M5 15V10H11V15";
          case "copy" -> "M6 6H15V15H6ZM10 3V1H1V10H3";
          case "braces" ->
              "M6 1Q3 1 3 4V6L1 8L3 10V12Q3 15 6 15M10 1Q13 1 13 4V6L15 8L13 10V12Q13 15 10 15";
          case "play" -> "M3 2L14 8L3 14Z";
          case "stop" -> "M3 3H13V13H3Z";
          case "send" -> "M2 15L36 2L23 36L17 21Z M17 21L36 2";
          case "down" -> "M2 5L7 10L12 5";
          case "right" -> "M4 2L9 7L4 12";
          default -> "M1 8H4L7 1L10 15L13 8H16";
        });
    return style(s, "icon");
  }

  static Button button(String symbol, String label, String tip, Runnable action) {
    var b = new Button(label, symbol == null ? null : icon(symbol));
    b.setOnAction(e -> action.run());
    b.setFocusTraversable(false);
    b.setTooltip(new Tooltip(tip));
    b.setAccessibleText(tip);
    return b;
  }

  private static final Pattern TOKEN =
      Pattern.compile(
          "(?m)^###.*|^(?:#|//).*|^(?:GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS|TRACE|CONNECT|GRAPHQL|WEBSOCKET)\\b|\\{\\{[^{}\\n"
              + "]+}}|^@[^\\s=]+|^[A-Za-z][\\w-]*(?=:)|\"(?:[^\"\\\\\\n"
              + "]++|\\\\.)*+\"|\\b(?:true|false|null|[0-9]+)\\b");

  static void highlight(CodeArea area) {
    String source = area.getText();
    if (source.isEmpty() || source.length() > 120000) return;
    var spans = new StyleSpansBuilder<Collection<String>>();
    int last = 0;
    var matcher = TOKEN.matcher(source);
    while (matcher.find()) {
      String v = matcher.group();
      String type =
          switch (v.charAt(0)) {
            case '#', '/' -> v.startsWith("###") ? "section" : "comment";
            case '{', '@' -> "variable";
            case '"' ->
                source
                        .substring(matcher.end(), Math.min(source.length(), matcher.end() + 1))
                        .equals(":")
                    ? "key"
                    : "literal";
            default ->
                matcher.end() < source.length() && source.charAt(matcher.end()) == ':'
                    ? "key"
                    : v.equals("GET") ? "get" : v.equals("DELETE") ? "delete" : "number";
          };
      spans.add(List.of(), matcher.start() - last);
      spans.add(List.of(type), v.length());
      last = matcher.end();
    }
    spans.add(List.of(), source.length() - last);
    area.setStyleSpans(0, spans.create());
  }
}
