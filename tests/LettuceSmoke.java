import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.protocol.ProtocolVersion;
import java.net.*;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Optional external-client smoke. Only connects to its own disposable JVM. */
public class LettuceSmoke {
    private static Process start(String jar, int port, Path dir) throws Exception {
        Process p = new ProcessBuilder("java", "-Xmx256m", "-jar", jar, "--port", String.valueOf(port))
                .directory(dir.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            for (int i=0; i<100 && p.isAlive(); i++) {
                try (Socket s = new Socket("127.0.0.1", port)) {
                    Thread.sleep(100);
                    if (p.isAlive()) return p;
                } catch (ConnectException e) { Thread.sleep(50); }
            }
            throw new IllegalStateException("Child server failed to start");
        } catch (Exception e) {
            p.destroyForcibly();
            throw e;
        }
    }

    public static void main(String[] args) throws Exception {
        String jar = Path.of(args[0]).toAbsolutePath().toString();
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        Path dir = Files.createTempDirectory("omcache-lettuce");
        Process p = start(jar, port, dir);
        RedisClient client = RedisClient.create("redis://127.0.0.1:"+port+"?timeout=3s");
        try {
            client.setOptions(ClientOptions.builder().protocolVersion(ProtocolVersion.RESP2)
                    .autoReconnect(true).pingBeforeActivateConnection(true).build());
            try (var connection = client.connect()) {
                String key = "lettuce:" + UUID.randomUUID();
                var async = connection.async();
                connection.setAutoFlushCommands(false);
                var set = async.set(key, "12");
                var inc = async.incr(key);
                var get = async.get(key);
                connection.flushCommands();
                connection.setAutoFlushCommands(true);
                if (!"OK".equals(set.get(3, TimeUnit.SECONDS)) || inc.get(3, TimeUnit.SECONDS)!=13L
                        || !"13".equals(get.get(3, TimeUnit.SECONDS))) throw new AssertionError("Pipeline");
                p.destroy();
                if (!p.waitFor(5, TimeUnit.SECONDS)) throw new AssertionError("Shutdown");
                p = start(jar, port, dir);
                if (!"PONG".equals(async.ping().get(8, TimeUnit.SECONDS))) throw new AssertionError("Reconnect");
                System.out.println("PASS RESP2 activation, pipeline and reconnect");
            }
        } finally {
            client.shutdown();
            p.destroyForcibly().waitFor();
            Files.deleteIfExists(dir);
        }
    }
}
