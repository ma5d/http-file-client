package local.httpfx;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

public enum Engine {
  IJHTTP("JetBrains ijhttp"),
  HTTPYAC("httpYac CLI");
  private final String label;

  Engine(String label) {
    this.label = label;
  }

  public String toString() {
    return label;
  }

  ProcessBuilder prepare(Path file, String executable, String environment, String javaHome)
      throws IOException {
    return prepare(file, executable, environment, javaHome, 0);
  }

  ProcessBuilder prepare(
      Path file, String executable, String environment, String javaHome, int line)
      throws IOException {
    Path source = file.toRealPath();
    if (!Files.isRegularFile(source) || !source.toString().matches("(?is).*\\.(http|rest)"))
      throw new IOException("请选择 .http 或 .rest 文件");
    if (!environment.matches("[\\p{L}0-9_.-]*") || environment.startsWith("-"))
      throw new IOException("环境名仅支持文字、数字、点、下划线和连字符，不能以连字符开头");
    boolean windows = File.separatorChar == '\\';
    String path = executable.strip();
    if (path.isEmpty()) {
      String name = this == IJHTTP ? "ijhttp" : "httpyac";
      var extensions = windows ? List.of(".exe", ".bat", ".cmd") : List.of("");
      path =
          Arrays.stream(System.getenv("PATH").split(File.pathSeparator))
              .filter(d -> !d.isBlank() && Path.of(d).isAbsolute())
              .flatMap(d -> extensions.stream().map(ext -> Path.of(d, name + ext)))
              .filter(Files::isRegularFile)
              .map(Path::toString)
              .findFirst()
              .orElseThrow(() -> new IOException("未找到 " + name + "，请指定官方启动程序的绝对路径"));
    }
    if (!Path.of(path).isAbsolute() || !Files.isRegularFile(Path.of(path)))
      throw new IOException("引擎路径无效");
    List<String> args = new ArrayList<>(List.of(path));
    if (this == HTTPYAC) {
      args.addAll(List.of("send", source.toString(), "--no-color"));
      if (line > 0) args.addAll(List.of("--line", String.valueOf(line), "--json"));
      else args.add("--all");
    } else args.addAll(List.of("-L", "VERBOSE"));
    if (!environment.isBlank()) args.addAll(List.of("--env", environment));
    if (this == IJHTTP) args.add(source.toString());
    if (windows && path.matches("(?i).*\\.(cmd|bat)")) {
      for (var arg : args)
        if (arg.matches("(?s).*[&|<>^%!\"()\\r\\n].*"))
          throw new IOException("批处理启动参数包含特殊字符，请改用不含特殊字符的路径");
    }
    var pb =
        new ProcessBuilder(args).directory(source.getParent().toFile()).redirectErrorStream(true);
    if (this == IJHTTP && !javaHome.isBlank()) {
      Path home = Path.of(javaHome);
      if (!home.isAbsolute()
          || !Files.isRegularFile(home.resolve(windows ? "bin/java.exe" : "bin/java")))
        throw new IOException("ijhttp 的 JAVA_HOME 无效");
      pb.environment().put("JAVA_HOME", home.toString());
      pb.environment()
          .put("PATH", home.resolve("bin") + File.pathSeparator + System.getenv("PATH"));
    }
    return pb;
  }

  public record Result(int exitCode, String output) {}

  static Result run(ProcessBuilder pb, Duration timeout) throws Exception {
    Process child = pb.start();
    try {
      child.getOutputStream().close();
      var reader =
          new FutureTask<String>(
              () -> {
                try (var stream = child.getInputStream()) {
                  byte[] data = stream.readNBytes(1024 * 1024);
                  boolean more = stream.transferTo(OutputStream.nullOutputStream()) > 0;
                  return new String(data, StandardCharsets.UTF_8) + (more ? "\n[仅显示前 1 MiB]" : "");
                }
              });
      Thread.startVirtualThread(reader);
      if (!child.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS))
        throw new TimeoutException("引擎执行超时");
      return new Result(child.exitValue(), reader.get(3, TimeUnit.SECONDS));
    } finally {
      if (child.isAlive()) {
        var descendants = child.descendants().toList();
        child.destroyForcibly();
        descendants.reversed().forEach(ProcessHandle::destroyForcibly);
      }
    }
  }
}
