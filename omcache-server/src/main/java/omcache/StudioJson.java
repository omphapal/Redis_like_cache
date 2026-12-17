package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.*;

/**
 * Strict, intentionally shallow request format. Only a flat object containing strings, unsigned
 * integers and arrays of strings is part of the Studio API.
 */
final class StudioJson {
  private final String text;
  private int pos;

  private StudioJson(String text) {
    this.text = text;
  }

  static Map<String, Object> parse(String text) {
    return new StudioJson(text).request();
  }

  private Map<String, Object> request() {
    var fields = new HashMap<String, Object>();
    require('{');
    if (!take('}')) {
      do {
        String key = string();
        require(':');
        Object value;
        if (take('[')) {
          List<String> args = new ArrayList<>();
          if (!take(']')) {
            do {
              if (args.size() >= 128) throw new IllegalArgumentException();
              args.add(string());
            } while (take(','));
            require(']');
          }
          value = args;
        } else if (peek() == '"') {
          value = string();
        } else {
          int from = pos;
          while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') pos++;
          if (pos - from > 1 && text.charAt(from) == '0') throw new IllegalArgumentException();
          value = Long.valueOf(text.substring(from, pos));
        }
        if (fields.put(key, value) != null || fields.size() > 8)
          throw new IllegalArgumentException();
      } while (take(','));
      require('}');
    }
    if (peek() != -1) throw new IllegalArgumentException();
    return fields;
  }

  private int peek() {
    while (pos < text.length() && " \t\n\r".indexOf(text.charAt(pos)) >= 0) pos++;
    return pos == text.length() ? -1 : text.charAt(pos);
  }

  private boolean take(char c) {
    if (peek() != c) return false;
    pos++;
    return true;
  }

  private void require(char c) {
    if (!take(c)) throw new IllegalArgumentException();
  }

  private char next() {
    if (pos >= text.length()) throw new IllegalArgumentException();
    return text.charAt(pos++);
  }

  private String string() {
    require('"');
    var b = new StringBuilder();
    for (; ; ) {
      char c = next();
      if (c == '"') {
        if (!UTF_8.newEncoder().canEncode(b)) throw new IllegalArgumentException();
        return b.toString();
      }
      if (c < 32) throw new IllegalArgumentException();
      if (c == '\\') {
        c =
            switch (next()) {
              case '"' -> '"';
              case '/' -> '/';
              case '\\' -> '\\';
              case 'b' -> '\b';
              case 'f' -> '\f';
              case 'n' -> '\n';
              case 'r' -> '\r';
              case 't' -> '\t';
              case 'u' -> {
                int code = 0;
                for (int i = 0; i < 4; i++) {
                  char digit = next();
                  int n = Character.digit(digit, 16);
                  if (digit > 127 || n < 0) throw new IllegalArgumentException();
                  code = code * 16 + n;
                }
                yield (char) code;
              }
              default -> throw new IllegalArgumentException();
            };
      }
      b.append(c);
    }
  }

  static String encode(Object value) {
    var b = new StringBuilder();
    append(b, value);
    return b.toString();
  }

  private static void append(StringBuilder b, Object v) {
    if (v == null || v instanceof Number || v instanceof Boolean) b.append(v);
    else if (v instanceof byte[] data) quote(b, new String(data, UTF_8));
    else if (v instanceof String s) quote(b, s);
    else if (v instanceof Map<?, ?> map) {
      b.append('{');
      boolean first = true;
      for (var e : map.entrySet()) {
        if (!first) b.append(',');
        first = false;
        quote(b, (String) e.getKey());
        append(b.append(':'), e.getValue());
      }
      b.append('}');
    } else if (v instanceof Object[] a) append(b, Arrays.asList(a));
    else if (v instanceof Iterable<?> list) {
      b.append('[');
      boolean first = true;
      for (Object item : list) {
        if (!first) b.append(',');
        first = false;
        append(b, item);
      }
      b.append(']');
    } else throw new IllegalStateException("Unexpected Studio data type");
  }

  private static void quote(StringBuilder b, String s) {
    b.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '"' || c == '\\') b.append('\\').append(c);
      else if (c < 32) {
        String hex = "0123456789abcdef";
        b.append("\\u00").append(hex.charAt(c >> 4)).append(hex.charAt(c & 15));
      } else b.append(c);
    }
    b.append('"');
  }
}
