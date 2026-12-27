package local.httpfx;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

/** Stores only the most recent response in the current Windows user profile. */
final class ResponseStore {
  private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
  private static final Path FILE =
      Path.of(System.getProperty("user.home"), ".http-file-client", "last-response.json");

  record Saved(String timestamp, String target, Document.Reply reply, long durationMillis) {}

  static void save(String target, Document.Reply reply, long durationMillis) throws IOException {
    Files.createDirectories(FILE.getParent());
    Path temporary = FILE.resolveSibling(FILE.getFileName() + ".tmp");
    Files.writeString(
        temporary,
        JSON.toJson(new Saved(Instant.now().toString(), target, reply, durationMillis)),
        StandardCharsets.UTF_8);
    try {
      Files.move(
          temporary,
          FILE,
          StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
    } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
      Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  static Saved load() {
    try {
      if (!Files.isRegularFile(FILE)) return null;
      return JSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), Saved.class);
    } catch (RuntimeException | IOException ex) {
      return null;
    }
  }

  static Path location() {
    return FILE;
  }
}
