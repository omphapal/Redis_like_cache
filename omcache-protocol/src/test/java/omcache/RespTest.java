package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

class RespTest {
  @Test
  void everyBoundary() throws Exception {
    byte[][] args = {"SET".getBytes(), {0, -1, 13, 10}, new byte[0]};
    byte[] frame = Resp.encode(args);
    for (int i = 0; i < frame.length; i++) {
      var d = new Resp.Decoder();
      assertNull(d.next(ByteBuffer.wrap(frame, 0, i)));
      assertArrayEquals(args, d.next(ByteBuffer.wrap(frame, i, frame.length - i)));
      assertEquals(0, d.reserved());
    }
    var d = new Resp.Decoder();
    byte[][] got = null;
    for (byte b : frame) got = d.next(ByteBuffer.wrap(new byte[] {b}));
    assertArrayEquals(args, got);
  }

  @Test
  void invalid() {
    for (String text :
        new String[] {"*0\r\n", "*-2\r\n", "*1\rX", "*1\r\n$1048577\r\n", "*1\r\n$1\r\nx\r!"})
      assertThrows(
          IOException.class, () -> new Resp.Decoder().next(ByteBuffer.wrap(text.getBytes())));
  }

  @Test
  void nested() throws Exception {
    Object[] v = {null, "OK", 1L, new Object[] {new Resp.Error("ERR bad"), new byte[] {-1, 12, 0}}};
    assertArrayEquals(v, (Object[]) Resp.read(new ByteArrayInputStream(Resp.encode(v))));
    assertThrows(
        IOException.class,
        () -> Resp.read(new ByteArrayInputStream("*1\r\n".repeat(40).getBytes())));
  }
}
