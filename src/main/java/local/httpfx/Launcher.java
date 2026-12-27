package local.httpfx;

import static local.httpfx.Views.*;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.prefs.Preferences;
import javafx.animation.PauseTransition;
import javafx.application.*;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.*;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.*;

public class Launcher {
  public static void main(String[] args) {
    Application.launch(Window.class, args);
  }

  public static class Window extends Application {
    final Preferences prefs = Preferences.userNodeForPackage(Launcher.class);
    final CodeArea editor = new CodeArea(), output = new CodeArea();
    final ComboBox<Engine> engines = new ComboBox<>();
    final TextField env = new TextField(), search = new TextField();
    final Label count = text("工作区"),
        title = text("请求"),
        status = text(""),
        stats = text("", "muted"),
        foot = text(""),
        position = text(""),
        message = text("等待发送请求", "message"),
        caption = text("", "caption");
    final VBox files = new VBox(3), empty = new VBox(16), welcome = new VBox(14);
    final Button folder = button("folder", "切换目录", "切换工作区", this::choose),
        save = button("save", "", "保存 Ctrl+S", this::save),
        format = button("braces", "格式化", "格式化 JSON  Shift+Alt+F", this::format),
        run = button("play", "运行", "Ctrl+Enter", this::execute),
        copy = button("copy", "", "复制响应", this::copy);
    final ToggleButton http = new ToggleButton("仅 .http"),
        rest = new ToggleButton("含 .rest"),
        deep = new ToggleButton("子目录");
    final List<Button> tabs = new ArrayList<>();
    final Map<Integer, Button> links = new HashMap<>();
    final Set<Path> collapsed = new HashSet<>();
    final PauseTransition delay = new PauseTransition(javafx.util.Duration.millis(140));
    Stage stage;
    HBox header;
    VBox sidebar;
    Node editorPane, outputPane;
    Path root, file;
    List<Path> paths = List.of();
    List<Document.Request> items = List.of();
    String disk = "", original = "", newline = "\n";
    boolean loading, bom;
    int scanId;
    Thread worker;
    Integer runningLine;
    Document.Reply reply;
    String displayedResponseKey;
    String pendingRequestName;
    final String css = Launcher.class.getResource("/theme.css").toExternalForm();

    public void start(Stage s) {
      stage = s;
      engines.getItems().addAll(Engine.values());
      engines.setValue(Engine.valueOf(prefs.get("engine", "IJHTTP")));
      engines.setOnAction(
          e -> {
            prefs.put("engine", engines.getValue().name());
            gutter();
            update();
          });
      env.setPromptText("默认环境");
      env.setPrefWidth(112);
      env.setMaxWidth(140);
      var appIcon = new ImageView(new Image(Launcher.class.getResourceAsStream("/http-file-client-32.png")));
      appIcon.setFitWidth(27);
      appIcon.setFitHeight(27);
      var logo = style(new StackPane(appIcon), "logo");
      var brand = new HBox(text("Http", "brand"), text("FX", "brand", "green"));
      brand.setAlignment(Pos.CENTER_LEFT);
      header =
          row(
              "header",
              logo,
              brand,
              text("  /  ", "muted"),
              folder,
              icon("down"),
              space(),
              engines,
              icon("globe"),
              env,
              button("settings", "", "引擎设置", this::settings));
      var split = new SplitPane(left(), middle(), right());
      split.setDividerPositions(.215, .622);
      var bottom = row("footer", icon("activity"), foot, space(), position);
      var scene = new Scene(new BorderPane(split, header, null, bottom, null), 1330, 820);
      scene.getStylesheets().add(css);
      scene.getAccelerators().put(KeyCombination.keyCombination("Ctrl+S"), this::save);
      scene.getAccelerators().put(KeyCombination.keyCombination("Ctrl+Enter"), this::execute);
      scene.getAccelerators().put(KeyCombination.keyCombination("Shift+Alt+F"), this::format);
      s.setScene(scene);
      s.setOnShown(e -> NativeCaption.apply());
      s.setTitle("HTTP File Client");
      s.setMinWidth(980);
      s.setMinHeight(530);
      s.setOnCloseRequest(
          e -> {
            if (!discard() || worker != null && !confirm("中止运行并退出？")) e.consume();
            else if (worker != null) worker.interrupt();
          });
      s.show();
      update();
      restoreLastResponse();
      var protocolTarget = protocolTarget();
      if (protocolTarget != null && Files.isRegularFile(protocolTarget.file())) {
        pendingRequestName = protocolTarget.name();
        prefs.put("workspace", protocolTarget.file().getParent().toString());
        prefs.put("last", protocolTarget.file().toString());
        scan(protocolTarget.file().getParent());
      } else {
        var last = Path.of(prefs.get("workspace", "examples")).toAbsolutePath();
        if (Files.isDirectory(last)) scan(last);
      }
    }

    record ProtocolTarget(Path file, String name) {}

    ProtocolTarget protocolTarget() {
      for (String raw : getParameters().getRaw()) {
        if (!raw.regionMatches(true, 0, "hfc://", 0, 6)) continue;
        try {
          int queryStart = raw.indexOf('?');
          if (queryStart < 0) continue;
          var values = new HashMap<String, String>();
          for (String item : raw.substring(queryStart + 1).split("&", -1)) {
            int equals = item.indexOf('=');
            if (equals >= 0)
              values.put(item.substring(0, equals).toLowerCase(), item.substring(equals + 1));
          }
          String folder = values.get("folder"), file = values.get("file");
          if (folder == null || file == null || folder.isBlank() || file.isBlank()) continue;
          var base = Path.of(stripQuotes(folder));
          var candidate = Path.of(stripQuotes(file));
          var path = (candidate.isAbsolute() ? candidate : base.resolve(candidate)).toAbsolutePath().normalize();
          if (path.toString().matches("(?i).*\\.(http|rest)"))
            return new ProtocolTarget(path, values.getOrDefault("name", ""));
        } catch (RuntimeException ignored) {
          // Invalid browser URL; continue with the normal workspace.
        }
      }
      return null;
    }

    String stripQuotes(String value) {
      return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
          ? value.substring(1, value.length() - 1)
          : value;
    }

    VBox left() {
      var nav =
          row(
              "nav",
              count,
              space(),
              button("folder", "", "打开目录", this::choose),
              button(
                  "refresh",
                  "",
                  "刷新目录与文件",
                  () -> {
                    if (root != null && discard()) scan(root);
                  }));
      search.setPromptText("搜索文件…");
      search.textProperty().addListener((o, a, b) -> tree());
      HBox.setHgrow(search, Priority.ALWAYS);
      var group = new ToggleGroup();
      http.setToggleGroup(group);
      rest.setToggleGroup(group);
      http.setSelected(true);
      deep.setSelected(true);
      for (var b : List.of(http, rest, deep))
        b.setOnAction(
            e -> {
              if (group.getSelectedToggle() == null) b.setSelected(true);
              tree();
            });
      var scroll = new ScrollPane(files);
      scroll.setFitToWidth(true);
      scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
      VBox.setVgrow(scroll, Priority.ALWAYS);
      sidebar =
          style(
              new VBox(
                  nav,
                  row("search", icon("search"), search),
                  row("filters", http, rest, deep),
                  scroll),
              "sidebar");
      sidebar.setMinWidth(225);
      return sidebar;
    }

    VBox middle() {
      style(run, "primary");
      title.setMinWidth(40);
      format.setMinWidth(Region.USE_PREF_SIZE);
      run.setMinWidth(Region.USE_PREF_SIZE);
      var nav = row("nav", icon("file"), title, space(), format, save, run);
      editorPane = new VirtualizedScrollPane<>(editor);
      welcome.setAlignment(Pos.CENTER);
      welcome
          .getChildren()
          .addAll(
              icon("folder"),
              button(null, "打开工作区", "选择目录", this::choose),
              button(null, "打开请求文件", "打开 .http / .rest", this::chooseFile));
      var stack = new StackPane(editorPane, welcome);
      VBox.setVgrow(stack, Priority.ALWAYS);
      delay.setOnFinished(e -> parse());
      editor
          .textProperty()
          .addListener(
              (o, a, b) -> {
                if (!loading) {
                  delay.playFromStart();
                  update();
                }
              });
      editor.currentParagraphProperty().addListener(
          (o, a, b) -> {
            if (worker == null) showStoredResponse();
            styleRequestBlocks();
            update();
          });
      var box = new VBox(nav, stack);
      box.setMinWidth(355);
      return box;
    }

    VBox right() {
      var bar = row("tabs");
      for (String name : List.of("Body", "Headers", "Raw")) {
        int i = tabs.size();
        var b = button(null, name, name, () -> showTab(i));
        tabs.add(b);
        bar.getChildren().add(b);
      }
      bar.getChildren().addAll(space(), copy);
      output.setEditable(false);
      output.setWrapText(true);
      outputPane = new VirtualizedScrollPane<>(output);
      empty.setAlignment(Pos.CENTER);
      empty
          .getChildren()
          .addAll(
              icon("send"),
              message,
              row("hint", text("点击运行或按", "muted"), text("Ctrl ↵", "keycap")));
      ((HBox) empty.getChildren().getLast()).setAlignment(Pos.CENTER);
      var stack = new StackPane(outputPane, empty);
      VBox.setVgrow(stack, Priority.ALWAYS);
      clear();
      var box =
          new VBox(
              row("nav", icon("braces"), text("响应"), space(), status, stats), bar, stack, caption);
      box.setMinWidth(270);
      return box;
    }

    void clear() {
      reply = null;
      status.setText("");
      stats.setText("");
      caption.setManaged(false);
      caption.setVisible(false);
      message.setText("等待发送请求");
      showTab(0);
    }

    void restoreLastResponse() {
      var entry = ResponseStore.loadLatest();
      if (entry == null || entry.saved().reply() == null) return;
      displayedResponseKey = entry.key();
      var saved = entry.saved();
      reply = saved.reply();
      status.setText(reply.status().isBlank() ? "上次结果" : reply.status());
      stats.setText(saved.durationMillis() + " ms   " + reply.size());
      caption.setText("上次结果 · " + saved.target());
      caption.setVisible(true);
      caption.setManaged(true);
      message.setText("已恢复上次请求结果");
      showTab(reply.body() == null ? 2 : 0);
    }

    void showStoredResponse() {
      if (file == null) return;
      var entry = ResponseStore.load(file, current());
      if (entry == null) {
        if (displayedResponseKey == null) return;
        clear();
        displayedResponseKey = null;
        return;
      }
      if (entry.key().equals(displayedResponseKey)) return;
      displayedResponseKey = entry.key();
      var saved = entry.saved();
      reply = saved.reply();
      status.setText(reply.status().isBlank() ? "上次结果" : reply.status());
      stats.setText(saved.durationMillis() + " ms   " + reply.size());
      caption.setText("上次结果 · " + saved.target());
      caption.setVisible(true);
      caption.setManaged(true);
      message.setText("已恢复上次请求结果");
      showTab(reply.body() == null ? 2 : 0);
    }

    void showTab(int i) {
      empty.setVisible(reply == null);
      outputPane.setVisible(reply != null);
      copy.setDisable(reply == null);
      for (int n = 0; n < 3; n++) {
        var b = tabs.get(n);
        b.setDisable(reply == null || n < 2 && reply.body() == null);
        b.getStyleClass().remove("chosen");
        if (i == n) style(b, "chosen");
      }
      output.replaceText(
          reply == null ? "" : i == 0 ? reply.body() : i == 1 ? reply.headers() : reply.raw());
      output.getUndoManager().forgetHistory();
      output.moveTo(0);
      highlight(output);
    }

    void copy() {
      var c = new ClipboardContent();
      c.putString(output.getText());
      Clipboard.getSystemClipboard().setContent(c);
    }

    void choose() {
      var d = new DirectoryChooser();
      if (root != null && Files.isDirectory(root)) d.setInitialDirectory(root.toFile());
      var f = d.showDialog(stage);
      if (f != null && discard()) scan(f.toPath());
    }

    void chooseFile() {
      var d = new FileChooser();
      d.getExtensionFilters().add(new FileChooser.ExtensionFilter("HTTP", "*.http", "*.rest"));
      var f = d.showOpenDialog(stage);
      if (f != null && discard()) {
        prefs.put("last", f.toString());
        rest.setSelected(f.getName().toLowerCase().endsWith(".rest"));
        http.setSelected(!rest.isSelected());
        scan(f.toPath().getParent());
      }
    }

    void scan(Path dir) {
      int id = ++scanId;
      String snapshot = editor.getText();
      Path previous = file;
      count.setText("正在扫描…");
      Thread.startVirtualThread(
          () -> {
            try {
              var found = new ArrayList<Path>();
              Files.walkFileTree(
                  dir,
                  Set.of(),
                  18,
                  new SimpleFileVisitor<Path>() {
                    public FileVisitResult preVisitDirectory(
                        Path p, java.nio.file.attribute.BasicFileAttributes a) {
                      return !p.equals(dir)
                              && Set.of(".git", "node_modules", "target", ".idea", ".venv", "build")
                                  .contains(p.getFileName().toString())
                          ? FileVisitResult.SKIP_SUBTREE
                          : FileVisitResult.CONTINUE;
                    }

                    public FileVisitResult visitFile(
                        Path p, java.nio.file.attribute.BasicFileAttributes a) {
                      if (a.isRegularFile() && p.toString().matches("(?i).*\\.(http|rest)"))
                        found.add(p);
                      return found.size() >= 1500
                          ? FileVisitResult.TERMINATE
                          : FileVisitResult.CONTINUE;
                    }

                    public FileVisitResult visitFileFailed(Path p, java.io.IOException ex) {
                      return FileVisitResult.CONTINUE;
                    }
                  });
              found.sort(null);
              Platform.runLater(
                  () -> {
                    if (id != scanId) return;
                    if (!Objects.equals(previous, file)
                        || !snapshot.equals(editor.getText())
                        || worker != null) {
                      tree();
                      return;
                    }
                    root = dir;
                    paths = found;
                    collapsed.clear();
                    search.clear();
                    prefs.put("workspace", dir.toString());
                    folder.setText(
                        dir.getFileName() == null ? dir.toString() : dir.getFileName().toString());
                    folder.setTooltip(new Tooltip(dir.toString()));
                    var next =
                        paths.stream()
                            .filter(p -> p.toString().equals(prefs.get("last", "")) && visible(p))
                            .findFirst()
                            .orElseGet(
                                () ->
                                    paths.stream().filter(this::visible).findFirst().orElse(null));
                    load(next);
                  });
            } catch (Exception ex) {
              Platform.runLater(() -> error(ex));
            }
          });
    }

    boolean visible(Path p) {
      return (deep.isSelected() || p.getParent().equals(root))
          && (rest.isSelected() || p.toString().toLowerCase().endsWith(".http"))
          && root.relativize(p).toString().toLowerCase().contains(search.getText().toLowerCase());
    }

    void tree() {
      files.getChildren().clear();
      links.clear();
      var seen = new HashSet<Path>();
      int total = 0;
      outer:
      for (Path p : paths) {
        if (!visible(p)) continue;
        total++;
        Path parent = root;
        int pad = 6;
        for (Path part : root.relativize(p.getParent())) {
          if (part.toString().isEmpty()) continue;
          parent = parent.resolve(part);
          Path dir = parent;
          boolean shut = collapsed.contains(dir) && search.getText().isBlank();
          if (seen.add(dir)) {
            var b =
                button(
                    shut ? "right" : "down",
                    part.toString(),
                    dir.toString(),
                    () -> {
                      if (!collapsed.remove(dir)) collapsed.add(dir);
                      tree();
                    });
            b.setGraphic(row("dir", icon(shut ? "right" : "down"), icon("folder")));
            entry(b, pad);
          }
          if (shut) continue outer;
          pad += 14;
        }
        var b =
            button(
                "file",
                p.getFileName().toString(),
                p.toString(),
                () -> {
                  if (!p.equals(file) && discard()) load(p);
                });
        entry(b, pad);
        if (p.equals(file)) {
          style(b, "selected");
          for (var r : items) {
            var link =
                button(
                    null,
                    r.name(),
                    r.name(),
                    () -> {
                      editor.moveTo(r.line(), 0);
                      editor.requestFollowCaret();
                      editor.requestFocus();
                    });
            var method = text(r.method(), "method", r.method().toLowerCase());
            method.setMinWidth(44);
            link.setGraphic(method);
            links.put(r.line(), link);
            entry(link, pad + 18);
          }
        }
      }
      count.setText("工作区 · " + total);
      if (total == 0) files.getChildren().add(text("  没有匹配的文件", "muted"));
      update();
    }

    void entry(Button b, int pad) {
      style(b, "entry");
      b.setStyle("-fx-padding: 5 6 5 " + pad + ";");
      b.setMaxWidth(Double.MAX_VALUE);
      b.setMinWidth(0);
      files.getChildren().add(b);
    }

    void load(Path p) {
      try {
        if (p != null && Files.size(p) > 1024 * 1024) throw new java.io.IOException("文件超过 1 MiB");
        disk = p == null ? "" : Files.readString(p);
      } catch (Exception ex) {
        error(ex);
        p = null;
        disk = "";
      }
      file = p;
      if (p != null) prefs.put("last", p.toString());
      bom = disk.startsWith("\ufeff");
      newline = disk.contains("\r\n") ? "\r\n" : "\n";
      original = disk.substring(bom ? 1 : 0).replace("\r\n", "\n");
      loading = true;
      delay.stop();
      editor.replaceText(original);
      editor.moveTo(0);
      editor.getUndoManager().forgetHistory();
      loading = false;
      clear();
      parse();
      if (pendingRequestName != null && !pendingRequestName.isBlank()) {
        items.stream()
            .filter(r -> r.name().equals(pendingRequestName))
            .findFirst()
            .ifPresent(r -> editor.moveTo(r.line(), 0));
        pendingRequestName = null;
      }
    }

    void parse() {
      items = Document.requests(editor.getText());
      highlight(editor);
      styleRequestBlocks();
      gutter();
      tree();
    }

    void styleRequestBlocks() {
      for (int i = 0; i < editor.getParagraphs().size(); i++)
        editor.setParagraphStyle(i, java.util.List.of());
      var active = current();
      for (var request : items) {
        var styles = new java.util.ArrayList<String>();
        styles.add("request-block");
        if (active != null && request == active) styles.add("request-active");
        for (int line = request.start(); line < request.end(); line++)
          if (line < editor.getParagraphs().size()) editor.setParagraphStyle(line, styles);
      }
    }

    void gutter() {
      var numbers = LineNumberFactory.get(editor);
      editor.setParagraphGraphicFactory(i -> {
        var box = new HBox(numbers.apply(i));
        box.setAlignment(Pos.CENTER_LEFT);
        box.setMinHeight(25);
        if (engines.getValue() == Engine.HTTPYAC) {
          var request = items.stream().filter(r -> r.line() == i).findFirst().orElse(null);
          var slot = new StackPane();
          slot.setPrefWidth(22);
          if (request != null) {
            boolean running = runningLine != null && runningLine == i;
            var control = new Button("", icon(running ? "stop" : "play"));
            control.getStyleClass().add("gutter-control");
            control.setFocusTraversable(false);
            control.setTooltip(new Tooltip(running ? "取消当前请求" : "运行此请求"));
            control.setAccessibleText(running ? "取消当前请求" : "运行此请求");
            control.setDisable(worker != null && !running);
            control.setOpacity(running || current() == request ? 1 : 0);
            control.setOnMouseEntered(e -> control.setOpacity(1));
            control.setOnMouseExited(
                e -> {
                  if (runningLine == null && current() != request) control.setOpacity(0);
                });
            control.setOnAction(
                e -> {
                  if (worker != null) {
                    if (runningLine != null && runningLine == i) worker.interrupt();
                  } else if (i < editor.getParagraphs().size()) {
                    editor.moveTo(i, 0);
                    execute();
                  }
                  e.consume();
                });
            slot.getChildren().add(control);
          }
          box.getChildren().add(slot);
        }
        return box;
      });
    }

    Document.Request current() {
      int i = editor.getCurrentParagraph();
      return items.stream().filter(r -> i >= r.start() && i < r.end()).findFirst().orElse(null);
    }

    boolean dirty() {
      return file != null && !original.equals(editor.getText());
    }

    void update() {
      if (loading || editorPane == null) return;
      boolean busy = worker != null, changed = dirty();
      var active = current();
      links.forEach(
          (l, b) -> {
            b.getStyleClass().remove("active");
            if (active != null && l == active.line()) style(b, "active");
          });
      editorPane.setVisible(file != null);
      welcome.setVisible(file == null);
      title.setText(file == null ? "请求" : file.getFileName() + (changed ? " •" : ""));
      boolean all = engines.getValue() == Engine.IJHTTP;
      run.setText(busy ? "中止" : all ? "运行全部" : "运行");
      run.setDisable(!busy && (file == null || !all && active == null));
      save.setDisable(!changed || busy);
      format.setDisable(file == null || busy);
      sidebar.setDisable(busy);
      header.setDisable(busy);
      editor.setEditable(!busy);
      foot.setText(
          engines.getValue()
              + "    ·    "
              + items.size()
              + " 个请求    ·    "
              + (changed ? "未保存" : "本地文件"));
      position.setText(
          "UTF-8      "
              + newline.replace("\r", "CR").replace("\n", "LF")
              + "      Ln "
              + (editor.getCurrentParagraph() + 1));
    }

    boolean discard() {
      return !dirty() || confirm("放弃未保存的修改？");
    }

    boolean confirm(String msg) {
      var a = new Alert(Alert.AlertType.CONFIRMATION, msg, ButtonType.OK, ButtonType.CANCEL);
      a.setHeaderText(null);
      decorate(a);
      return a.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    void decorate(Dialog<?> a) {
      a.setOnShown(e -> NativeCaption.apply());
      a.initOwner(stage);
      a.getDialogPane().getStylesheets().add(css);
    }

    void error(Exception ex) {
      var a = new Alert(Alert.AlertType.ERROR, ex.getMessage());
      a.setHeaderText("操作失败");
      decorate(a);
      a.showAndWait();
    }

    boolean save() {
      if (worker != null || file == null) return false;
      if (!dirty()) return true;
      try {
        if (!Files.readString(file).equals(disk))
          throw new java.io.IOException("磁盘文件已更改，请先备份编辑内容再刷新");
        String value = (bom ? "\ufeff" : "") + editor.getText().replace("\n", newline);
        Files.writeString(file, value);
        disk = value;
        original = editor.getText();
        update();
        return true;
      } catch (Exception ex) {
        error(ex);
        return false;
      }
    }

    void format() {
      if (worker != null || file == null) return;
      try {
        parse();
        int a = editor.getSelection().getStart(), b = editor.getSelection().getEnd();
        if (a == b) {
          var r = current();
          if (r == null) return;
          String t = editor.getText();
          int first = editor.getAbsolutePosition(r.line(), 0);
          b =
              r.end() == editor.getParagraphs().size()
                  ? t.length()
                  : editor.getAbsolutePosition(r.end(), 0);
          a = t.indexOf("\n\n", first);
          if (a < 0 || a + 2 >= b) throw new IllegalArgumentException("请选中 JSON 内容");
          a += 2;
          while (b > a && Character.isWhitespace(t.charAt(b - 1))) b--;
        }
        editor.replaceText(a, b, Document.pretty(editor.getText(a, b)));
      } catch (Exception ex) {
        error(ex);
      }
    }

    void settings() {
      var d = new Dialog<ButtonType>();
      decorate(d);
      var engine = engines.getValue();
      d.setTitle(engine + " · 设置");
      var exe = new TextField(prefs.get(engine.name(), ""));
      exe.setPromptText("留空从 PATH 查找");
      exe.setPrefWidth(365);
      var home = new TextField(prefs.get("javaHome", ""));
      var seconds = new Spinner<Integer>(1, 3600, prefs.getInt("seconds", 60));
      var box =
          new VBox(
              10,
              text("引擎启动文件"),
              row(
                  "field",
                  exe,
                  button(
                      "folder",
                      "浏览",
                      "选择程序",
                      () -> {
                        var f = new FileChooser().showOpenDialog(stage);
                        if (f != null) exe.setText(f.toString());
                      })));
      if (engine == Engine.IJHTTP)
        box.getChildren()
            .addAll(
                text("JAVA_HOME"),
                row(
                    "field",
                    home,
                    button(
                        "folder",
                        "浏览",
                        "选择 JDK",
                        () -> {
                          var f = new DirectoryChooser().showDialog(stage);
                          if (f != null) home.setText(f.toString());
                        })));
      HBox.setHgrow(home, Priority.ALWAYS);
      box.getChildren().add(row("field", text("超时（秒）"), seconds));
      d.getDialogPane().setContent(box);
      d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
      if (d.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
        prefs.put(engine.name(), exe.getText());
        prefs.put("javaHome", home.getText());
        prefs.putInt("seconds", seconds.getValue());
      }
    }

    void execute() {
      if (worker != null) {
        worker.interrupt();
        return;
      }
      if (file == null) return;
      delay.stop();
      parse();
      var r = current();
      var engine = engines.getValue();
      boolean all = engine == Engine.IJHTTP;
      if (!all && r == null) return;
      String name = env.getText().strip(),
          target = all ? "整个文件（所有请求和脚本）" : r.method() + "  " + r.name();
      var request = all ? null : r;
      // Execution is immediate. Unsaved editor content is saved automatically
      // so the selected engine always receives the text currently visible.
      if (!save()) return;
      try {
        if (!Files.readString(file).equals(disk)) throw new java.io.IOException("文件已更改，请刷新后执行");
        var pb =
            engine.prepare(
                file,
                prefs.get(engine.name(), ""),
                name,
                prefs.get("javaHome", ""),
                all ? 0 : r.line() + 1);
        clear();
        message.setText("正在发送请求…");
        runningLine = all || r == null ? null : r.line();
        gutter();
        run.setGraphic(icon("stop"));
        style(run, "stop");
        long start = System.nanoTime();
        worker =
            Thread.ofPlatform()
                .unstarted(
                    () -> {
                      try {
                        var result =
                            Engine.run(pb, Duration.ofSeconds(prefs.getInt("seconds", 60)));
                        var decoded = Document.decode(result.output());
                        Platform.runLater(
                            () -> finish(decoded, "退出码 " + result.exitCode(), target, start, request));
                      } catch (Exception ex) {
                        Platform.runLater(
                            () ->
                                finish(
                                    new Document.Reply(
                                        null,
                                        null,
                                        ex instanceof InterruptedException ? "已中止" : ex.toString(),
                                        "",
                                        ""),
                                    "未完成",
                                    target,
                                    start, request));
                      }
                    });
        update();
        worker.start();
      } catch (Exception ex) {
        error(ex);
      }
    }

      void finish(Document.Reply data, String code, String target, long start, Document.Request request) {
      worker = null;
      runningLine = null;
      gutter();
      run.getStyleClass().remove("stop");
      run.setGraphic(icon("play"));
      reply = data;
      long duration = (System.nanoTime() - start) / 1_000_000;
      try {
        ResponseStore.save(file, request, target, data, duration);
        displayedResponseKey = ResponseStore.key(file, request);
      } catch (java.io.IOException ignored) {
        // A response is still shown even when the local history file cannot be written.
      }
      status.setText(data.status().isEmpty() ? code : data.status());
      status.setStyle(
          "-fx-text-fill: "
              + (data.status().matches("[45].*") || code.equals("未完成") ? "#ff8b91" : "#6de4c2")
              + ";");
      stats.setText(duration + " ms   " + data.size());
      caption.setText(target);
      caption.setVisible(true);
      caption.setManaged(true);
      showTab(data.body() == null ? 2 : 0);
        styleRequestBlocks();
        update();
    }
  }
}
