package local.httpfx;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stores the most recent response for each request in the current user profile. */
final class ResponseStore {
  private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
  private static final Path FILE =
      Path.of(System.getProperty("user.home"), ".http-file-client", "responses.json");

  record Saved(String timestamp, String target, Document.Reply reply, long durationMillis) {}
  record Entry(String key, Saved saved) {}
  private record Database(String lastKey, Map<String, Saved> entries) {}

  static void save(Path file, Document.Request request, String target, Document.Reply reply,
      long durationMillis) throws IOException {
    String key = key(file, request);
    var db = readDatabase();
    var entries = new LinkedHashMap<>(db.entries());
    entries.put(key, new Saved(Instant.now().toString(), target, reply, durationMillis));
    writeDatabase(new Database(key, entries));
  }

  static Entry load(Path file, Document.Request request) {
    String key = key(file, request);
    var db = readDatabase();
    var saved = db.entries().get(key);
    if (saved == null && request != null) saved = db.entries().get(key(file, null));
    return saved == null ? null : new Entry(key, saved);
  }

  static Entry loadLatest() {
    var db = readDatabase();
    var saved = db.lastKey() == null ? null : db.entries().get(db.lastKey());
    return saved == null ? null : new Entry(db.lastKey(), saved);
  }

  static String key(Path file, Document.Request request) {
    String path = file.toAbsolutePath().normalize().toString().toLowerCase();
    return request == null ? path + "\n[file]" : path + "\n" + request.method() + "\n" + request.name();
  }

  private static Database readDatabase() {
    try {
      if (!Files.isRegularFile(FILE)) return new Database(null, Map.of());
      var object = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
      if (!object.has("entries")) {
        var old = JSON.fromJson(object, Saved.class);
        return old == null ? new Database(null, Map.of()) : new Database(null, Map.of("[legacy]", old));
      }
      Map<String, Saved> entries =
          JSON.fromJson(object.get("entries"), new TypeToken<Map<String, Saved>>() {}.getType());
      return new Database(object.has("lastKey") ? object.get("lastKey").getAsString() : null,
          entries == null ? Map.of() : entries);
    } catch (RuntimeException | IOException ex) {
      return new Database(null, Map.of());
    }
  }

  private static void writeDatabase(Database database) throws IOException {
    Files.createDirectories(FILE.getParent());
    Path temporary = FILE.resolveSibling(FILE.getFileName() + ".tmp");
    Files.writeString(temporary, JSON.toJson(database), StandardCharsets.UTF_8);
    try {
      Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
      Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  static Path location() { return FILE; }
}
