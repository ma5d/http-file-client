package local.httpfx;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class EngineTest {
  @TempDir Path dir;

  @Test
  void arguments() throws Exception {
    var f = Files.createFile(dir.resolve("sample file.http")).toRealPath();
    var cli = Files.createFile(dir.resolve("ijhttp.bat")).toString();
    var pb = Engine.IJHTTP.prepare(f, cli, "qa", System.getProperty("java.home"));
    assertEquals(
        java.util.List.of(cli, "-L", "VERBOSE", "--env", "qa", f.toString()), pb.command());
    assertEquals(f.getParent().toFile(), pb.directory());
    assertThrows(java.io.IOException.class, () -> Engine.IJHTTP.prepare(f, cli, "--bad", ""));
  }

  private ProcessBuilder sleeper() throws Exception {
    var src =
        Files.writeString(
            dir.resolve("Sleep.java"),
            "class Sleep {public static void main(String[] args)throws Exception"
                + " {Thread.sleep(30000);}} ");
    return new ProcessBuilder(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(), src.toString());
  }

  @Test
  void timeout() throws Exception {
    var pb = sleeper();
    assertThrows(TimeoutException.class, () -> Engine.run(pb, Duration.ofMillis(250)));
  }

  @Test
  void cancel() throws Exception {
    var pb = sleeper();
    var t = new FutureTask<>(() -> Engine.run(pb, Duration.ofSeconds(30)));
    var thread = Thread.startVirtualThread(t);
    Thread.sleep(300);
    assertTrue(t.cancel(true));
    thread.join(3000);
    assertFalse(thread.isAlive());
  }

  @Test
  void responseStoreRoundTrip() throws Exception {
    var reply = new Document.Reply("{\"ok\":true}", "content-type: application/json", "raw", "200 OK", "15 B");
    var target = "GET http://127.0.0.1/test";
    var file = dir.resolve("sample.http");
    var request = new Document.Request(0, 0, 2, "GET", "test");
    ResponseStore.save(file, request, target, reply, 42);
    var saved = ResponseStore.load(file, request);
    assertNotNull(saved);
    assertEquals(target, saved.saved().target());
    assertEquals(reply.body(), saved.saved().reply().body());
    assertEquals(42, saved.saved().durationMillis());
  }

  @Test
  void localHttpYac() throws Exception {
    String cli = System.getProperty("httpyac.test");
    Assumptions.assumeTrue(cli != null);
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/sample",
        e -> {
          try (e) {
            var bytes = "HttpFX-Test-OK".getBytes();
            e.sendResponseHeaders(200, bytes.length);
            e.getResponseBody().write(bytes);
          }
        });
    server.start();
    try {
      var f =
          Files.writeString(
              dir.resolve("sample file.http"),
              "GET http://127.0.0.1:" + server.getAddress().getPort() + "/sample\n");
      var r = Engine.run(Engine.HTTPYAC.prepare(f, cli, "", ""), Duration.ofSeconds(20));
      assertEquals(0, r.exitCode(), r.output());
      assertTrue(r.output().contains("HttpFX-Test-OK"), r.output());
      Files.writeString(
          f, "### first\nGET http://127.0.0.1:1/unused\n\n### second\n" + Files.readString(f));
      var req = Document.requests(Files.readString(f)).get(1);
      assertEquals("second", req.name());
      var single =
          Engine.run(
              Engine.HTTPYAC.prepare(f, cli, "", "", req.line() + 1), Duration.ofSeconds(20));
      var reply = Document.decode(single.output());
      assertEquals("HttpFX-Test-OK", reply.body());
      assertTrue(reply.status().startsWith("200"));
    } finally {
      server.stop(0);
    }
  }
}
