package omcache;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** RESP2 framing. Requests are arrays of non-null bulk strings. */
public final class Resp {
  public static final Object NULL_ARRAY = new Object();

  public record Error(String message) {}

  public static final int MAX = 2 << 20;

  public static final class Decoder {
    private int state, size, length, pos, index, digits;
    private byte[][] args;

    public int reserved() {
      return size + (state == 3 ? length - pos : 0);
    }

    public int pending() {
      return size;
    }

    public byte[][] next(ByteBuffer in) throws IOException {
      while (in.hasRemaining()) {
        if (++size > MAX) throw new IOException("frame too large");
        int b = in.get() & 255;
        switch (state) {
          case 0 -> {
            if (b != (args == null ? '*' : '$'))
              throw new IOException("expected RESP array or bulk");
            length = digits = 0;
            state = 1;
          }
          case 1 -> {
            if (b == '\r' && digits > 0) state = 2;
            else if (b < '0' || b > '9' || ++digits > 8 || (length = 10 * length + b - '0') > MAX)
              throw new IOException("invalid length");
          }
          case 2 -> {
            if (b != '\n') throw new IOException("expected LF");
            if (args == null) {
              if (length < 1 || length > 4096) throw new IOException("argument count");
              args = new byte[length][];
              index = state = 0;
            } else {
              if (length > 1048576 || length + size > MAX)
                throw new IOException("argument too large");
              args[index] = new byte[length];
              pos = 0;
              state = length == 0 ? 4 : 3;
            }
          }
          case 3 -> {
            args[index][pos++] = (byte) b;
            int more = Math.min(in.remaining(), length - pos);
            in.get(args[index], pos, more);
            size += more;
            pos += more;
            if (pos == length) state = 4;
          }
          case 4 -> {
            if (b != '\r') throw new IOException("expected CR");
            state = 5;
          }
          case 5 -> {
            if (b != '\n') throw new IOException("expected LF");
            state = 0;
            if (++index == args.length) {
              var result = args;
              args = null;
              size = 0;
              return result;
            }
          }
        }
      }
      return null;
    }
  }

  public static byte[] encode(Object v) {
    var out = new ByteArrayOutputStream();
    write(out, v, 0);
    return out.toByteArray();
  }

  private static void line(ByteArrayOutputStream out, String s) {
    out.writeBytes(
        (s.replace('\r', ' ').replace('\n', ' ') + "\r\n").getBytes(StandardCharsets.UTF_8));
  }

  private static void write(ByteArrayOutputStream out, Object v, int depth) {
    if (depth > 32 || out.size() > 8 * MAX) throw new IllegalArgumentException("response limit");
    if (v == NULL_ARRAY) {
      line(out, "*-1");
      return;
    }
    switch (v) {
      case null -> line(out, "$-1");
      case Error e -> line(out, "-" + e.message());
      case String s -> line(out, "+" + s);
      case Number n -> line(out, ":" + n);
      case byte[] b -> {
        line(out, "$" + b.length);
        out.writeBytes(b);
        out.write(13);
        out.write(10);
      }
      case Object[] a -> {
        line(out, "*" + a.length);
        for (Object o : a) write(out, o, depth + 1);
      }
      default -> throw new IllegalArgumentException("unsupported response");
    }
  }

  public static Object read(InputStream in) throws IOException {
    return read(new DataInputStream(in), 0, new int[] {8 * MAX});
  }

  private static Object read(DataInputStream in, int depth, int[] budget) throws IOException {
    if (depth > 32 || --budget[0] < 0) throw new IOException("response limit");
    int tag = in.readUnsignedByte();
    var buf = new ByteArrayOutputStream();
    int c;
    while ((c = in.readUnsignedByte()) != 13) {
      if (c == 10 || buf.size() > 65536 || --budget[0] < 0) throw new IOException("bad line");
      buf.write(c);
    }
    if (in.readUnsignedByte() != 10) throw new IOException("bad line ending");
    String s = buf.toString(StandardCharsets.UTF_8);
    try {
      return switch (tag) {
        case '+' -> s;
        case '-' -> new Error(s);
        case ':' -> Long.valueOf(s);
        case '$', '*' -> {
          int n = Integer.parseInt(s);
          if (n == -1) yield null;
          if (n < 0 || n > budget[0]) throw new IOException("bad length");
          if (tag == '$') {
            budget[0] -= n;
            byte[] b = new byte[n];
            in.readFully(b);
            if (in.readUnsignedShort() != 3338) throw new IOException("bad end");
            yield b;
          }
          if (n > 262144 || (budget[0] -= 4 * n) < 0) throw new IOException("array limit");
          Object[] a = new Object[n];
          for (int i = 0; i < n; i++) a[i] = read(in, depth + 1, budget);
          yield a;
        }
        default -> throw new IOException("bad tag");
      };
    } catch (NumberFormatException e) {
      throw new IOException("bad number");
    }
  }
}
