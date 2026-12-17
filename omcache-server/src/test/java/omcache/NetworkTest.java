package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

class NetworkTest {
  Server server;
  Thread owner;
  int port;

  @BeforeEach
  void start() throws Exception {
    try (var s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      port = s.getLocalPort();
    }
    server = new Server(Options.parse("--port", "" + port));
    owner =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    server.run();
                  } catch (IOException e) {
                    throw new UncheckedIOException(e);
                  }
                });
  }

  @AfterEach
  void stop() throws Exception {
    server.stop();
    owner.join(3000);
    assertFalse(owner.isAlive());
  }

  Socket open() throws Exception {
    var s = new Socket("127.0.0.1", port);
    s.setSoTimeout(5000);
    return s;
  }

  byte[] frame(String cmd) {
    return Resp.encode(Arrays.stream(cmd.split(" ")).map(String::getBytes).toArray(byte[][]::new));
  }

  Object cmd(Socket s, String text) throws Exception {
    s.getOutputStream().write(frame(text));
    return Resp.read(s.getInputStream());
  }

  @Test
  void transaction() throws Exception {
    try (Socket a = open();
        Socket b = open()) {
      assertEquals("OK", cmd(a, "WATCH k"));
      assertEquals("OK", cmd(b, "SET k 1"));
      assertEquals(1L, cmd(b, "DEL k"));
      assertEquals("OK", cmd(a, "MULTI"));
      assertEquals("QUEUED", cmd(a, "SET k 9"));
      assertNull(cmd(a, "EXEC"));
      assertNull(cmd(b, "GET k"));
      cmd(a, "MULTI");
      cmd(a, "SET k a");
      cmd(a, "INCR k");
      cmd(a, "SET x 2");
      var arr = (Object[]) cmd(a, "EXEC");
      assertEquals("OK", arr[0]);
      assertInstanceOf(Resp.Error.class, arr[1]);
      assertEquals("OK", arr[2]);
      cmd(a, "MULTI");
      cmd(a, "SET k b");
      cmd(a, "GET");
      assertInstanceOf(Resp.Error.class, cmd(a, "EXEC"));
      assertArrayEquals("a".getBytes(), (byte[]) cmd(b, "GET k"));
      cmd(a, "MULTI");
      cmd(a, "DEL k");
      cmd(a, "DISCARD");
      assertEquals(1L, cmd(a, "EXISTS k"));
    }
  }

  @Test
  void pipelineConcurrency() throws Exception {
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<?>> jobs = new ArrayList<>();
      for (int i = 0; i < 12; i++)
        jobs.add(
            pool.submit(
                () -> {
                  try (var socket = open()) {
                    var buf = new ByteArrayOutputStream();
                    for (int n = 0; n < 500; n++) buf.write(frame("INCR total"));
                    socket.getOutputStream().write(buf.toByteArray());
                    var in = new BufferedInputStream(socket.getInputStream());
                    long last = 0;
                    for (int n = 0; n < 500; n++) {
                      long v = (Long) Resp.read(in);
                      assertTrue(v > last);
                      last = v;
                    }
                  }
                  return null;
                }));
      for (var f : jobs) f.get(12, TimeUnit.SECONDS);
      try (var socket = open()) {
        assertArrayEquals("6000".getBytes(), (byte[]) cmd(socket, "GET total"));
      }
    }
  }

  @Test
  void backpressureAndInvalid() throws Exception {
    try (Socket slow = open();
        Socket b = open();
        Socket broken = open()) {
      b.getOutputStream()
          .write(Resp.encode(new byte[][] {"SET".getBytes(), {97}, new byte[1048576]}));
      assertEquals("OK", Resp.read(b.getInputStream()));
      for (int i = 0; i < 100; i++) slow.getOutputStream().write(frame("GET a"));
      broken.getOutputStream().write("*-1\r\n".getBytes());
      assertInstanceOf(Resp.Error.class, Resp.read(broken.getInputStream()));
      assertEquals(-1, broken.getInputStream().read());
      assertEquals("PONG", cmd(b, "PING"));
    }
  }

  @Test
  void realExpiryAndReplacement() throws Exception {
    String k = "demo:" + UUID.randomUUID();
    try (var s = open()) {
      cmd(s, "SET " + k + " a PX 200");
      cmd(s, "SET " + k + " b");
      cmd(s, "SET marker a PX 250");
      long end = System.nanoTime() + 3000000000L;
      while (cmd(s, "GET marker") != null && System.nanoTime() < end) Thread.sleep(20);
      assertEquals(-2L, cmd(s, "PTTL marker"));
      assertArrayEquals(new byte[] {98}, (byte[]) cmd(s, "GET " + k));
      assertEquals(-1L, cmd(s, "PTTL " + k));
    }
  }

  @Test
  void rejectInvalidOptions() {
    for (String arg :
        new String[] {"--host 0.0.0.0", "--memory -1", "--aof", "--clients 2048", "--port 0"})
      assertThrows(IllegalArgumentException.class, () -> Options.parse(arg.split(" ")));
  }

  @Test
  void halfClosedPipeline() throws Exception {
    try (var s = open()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      for (int i = 0; i < 256; i++) out.write(frame("PING"));
      s.getOutputStream().write(out.toByteArray());
      s.shutdownOutput();
      var in = new BufferedInputStream(s.getInputStream());
      for (int i = 0; i < 256; i++) assertEquals("PONG", Resp.read(in));
      assertEquals(-1, in.read());
    }
  }

  @Test
  void publishAndPatterns() throws Exception {
    try (Socket pub = open();
        Socket sub = open()) {
      assertEquals(1L, ((Object[]) cmd(sub, "SUBSCRIBE weather:pune"))[2]);
      assertEquals(2L, ((Object[]) cmd(sub, "PSUBSCRIBE weather:*"))[2]);
      assertEquals(1L, ((Object[]) cmd(pub, "PUBSUB NUMSUB weather:pune"))[1]);
      assertInstanceOf(Resp.Error.class, cmd(sub, "SET blocked 1"));
      assertEquals(2L, cmd(pub, "PUBLISH weather:pune rain"));
      assertArrayEquals(
          new Object[] {"message".getBytes(), "weather:pune".getBytes(), "rain".getBytes()},
          (Object[]) Resp.read(sub.getInputStream()));
      assertArrayEquals(
          new Object[] {
            "pmessage".getBytes(),
            "weather:*".getBytes(),
            "weather:pune".getBytes(),
            "rain".getBytes()
          },
          (Object[]) Resp.read(sub.getInputStream()));
      cmd(sub, "UNSUBSCRIBE weather:pune");
      cmd(sub, "PUNSUBSCRIBE weather:*");
      assertEquals(0L, cmd(pub, "PUBLISH weather:pune rain"));
      assertEquals("PONG", cmd(sub, "PING"));
    }
  }
}
