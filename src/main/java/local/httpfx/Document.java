package local.httpfx;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

final class Document {
  record Request(int start, int line, int end, String method, String name) {}

  private static final Pattern METHOD =
      Pattern.compile(
          "^(GET|POST|PATCH|PUT|DELETE|HEAD|OPTIONS|CONNECT|TRACE|GRAPHQL|WEBSOCKET)\\s+(.+)");
  private static final Pattern NAME = Pattern.compile("^(?:#|//)\\s*@name\\s+(.+)");

  static List<Request> requests(String text) {
    var list = new ArrayList<Request>();
    var lines = text.split("\n", -1);
    int start = 0, line = -1;
    String name = "", method = "", url = "";
    for (int i = 0; i <= lines.length; i++) {
      String s = i == lines.length ? "###" : lines[i].strip();
      if (s.startsWith("###")) {
        if (line >= 0) list.add(new Request(start, line, i, method, name.isBlank() ? url : name));
        start = i;
        line = -1;
        name = s.substring(3).strip();
      } else if (line < 0) {
        var tag = NAME.matcher(s);
        if (tag.matches() && name.isBlank()) name = tag.group(1);
        var verb = METHOD.matcher(s);
        if (verb.matches()) {
          line = i;
          method = verb.group(1);
          url = verb.group(2);
        }
      }
    }
    return list;
  }

  private static final Gson JSON =
      new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

  static String pretty(String text) {
    var value = JsonParser.parseString(text);
    if (!value.isJsonArray() && !value.isJsonObject())
      throw new IllegalArgumentException("请选择 JSON 对象或数组");
    return JSON.toJson(value);
  }

  record Reply(String body, String headers, String raw, String status, String size) {}

  static Reply decode(String raw) {
    try {
      var entries = JsonParser.parseString(raw).getAsJsonObject().getAsJsonArray("requests");
      var r = entries.get(entries.size() - 1).getAsJsonObject().getAsJsonObject("response");
      var body = r.get("body");
      String data =
          body == null ? "" : body.isJsonPrimitive() ? body.getAsString() : JSON.toJson(body);
      if (data.length() < 120000)
        try {
          data = pretty(data);
        } catch (RuntimeException ignored) {
        }
      var headers = new StringBuilder();
      r.getAsJsonObject("headers")
          .entrySet()
          .forEach(
              e ->
                  headers
                      .append(e.getKey())
                      .append(": ")
                      .append(
                          e.getValue().isJsonPrimitive()
                              ? e.getValue().getAsString()
                              : e.getValue())
                      .append('\n'));
      var meta = r.getAsJsonObject("meta");
      return new Reply(
          data,
          headers.toString(),
          raw,
          r.get("statusCode").getAsString()
              + " "
              + (r.has("statusMessage") ? r.get("statusMessage").getAsString() : ""),
          meta != null && meta.has("size") ? meta.get("size").getAsString() : "");
    } catch (RuntimeException ignored) {
      return new Reply(null, null, raw, "", "");
    }
  }
}
