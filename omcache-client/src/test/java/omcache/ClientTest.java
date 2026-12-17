package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

@Timeout(10)
class ClientTest {
  private static ServerSocket server() throws IOException {
    return new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
  }

  @Test
  void pipeliningAndAsyncOrder() throws Exception {
    try (var server = server();
        var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
      var task =
          jobs.submit(
              () -> {
                try (Socket socket = server.accept()) {
                  socket.setSoTimeout(3000);
                  var in = socket.getInputStream();
                  var out = socket.getOutputStream();
                  for (int i = 0; i < 3; i++) assertInstanceOf(Object[].class, Resp.read(in));
                  for (Object reply : new Object[] {null, 9L, new Resp.Error("ERR example")})
                    out.write(Resp.encode(reply));
                  for (int i = 0; i < 2; i++) {
                    Object[] request = (Object[]) Resp.read(in);
                    out.write(Resp.encode(request[1]));
                  }
                }
                return null;
              });
      try (var client = OmCacheClient.connect("127.0.0.1", server.getLocalPort())) {
        var result =
            client.pipeline(
                List.of(
                    new String[] {"GET", "a"}, new String[] {"INCR", "b"}, new String[] {"BAD"}));
        assertNull(result.get(0));
        assertEquals(9L, result.get(1));
        assertEquals(new Resp.Error("ERR example"), result.get(2));
        var a = client.commandAsync("ECHO", "a");
        var b = client.commandAsync("ECHO", "b");
        assertArrayEquals(new byte[] {'b'}, (byte[]) b.get());
        assertArrayEquals(new byte[] {'a'}, (byte[]) a.get());
      }
      task.get();
    }
  }

  @Test
  void disconnectedWriteIsNeverReplayed() throws Exception {
    try (var server = server();
        var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
      var task =
          jobs.submit(
              () -> {
                try (Socket socket = server.accept()) {
                  Resp.read(socket.getInputStream());
                }
                return null;
              });
      try (var client = OmCacheClient.connect("127.0.0.1", server.getLocalPort())) {
        assertThrows(IOException.class, () -> client.command("INCR", "balance"));
        assertTrue(client.isClosed());
        assertThrows(SocketException.class, () -> client.command("PING"));
      }
      task.get();
    }
  }

  @Test
  void poolReusesStatelessConnection() throws Exception {
    try (var server = server();
        var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
      var task =
          jobs.submit(
              () -> {
                try (Socket socket = server.accept()) {
                  socket.setSoTimeout(3000);
                  for (int i = 0; i < 2; i++) {
                    Resp.read(socket.getInputStream());
                    socket.getOutputStream().write(Resp.encode("PONG"));
                  }
                }
                return null;
              });
      try (var pool =
          new ClientPool(
              1,
              Duration.ofSeconds(2),
              () -> OmCacheClient.connect("127.0.0.1", server.getLocalPort()))) {
        assertEquals("PONG", pool.command("PING"));
        assertThrows(IllegalArgumentException.class, () -> pool.command("MULTI"));
        assertEquals("PONG", pool.command("PING"));
      }
      task.get();
    }
  }
}
