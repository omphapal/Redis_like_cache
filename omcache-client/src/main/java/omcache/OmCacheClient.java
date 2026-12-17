package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/**
 * One ordered RESP2 connection. Each call owns the wire until the last reply. A transport error
 * poisons the connection. The caller decides whether it is safe to open another connection and
 * replay any particular command.
 */
public final class OmCacheClient implements AutoCloseable {
  private static final ScheduledThreadPoolExecutor TIMER =
      new ScheduledThreadPoolExecutor(
          1, Thread.ofPlatform().daemon().name("omcache-deadlines").factory());

  static {
    TIMER.setRemoveOnCancelPolicy(true);
  }

  private final Socket socket;
  private final InputStream input;
  private final OutputStream output;
  private final int timeoutMs;
  private final ExecutorService async =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.MILLISECONDS,
          new ArrayBlockingQueue<>(128),
          Thread.ofVirtual().name("omcache-client-", 0).factory());

  public static OmCacheClient connect(String host, int port) throws IOException {
    return connect(host, port, Duration.ofSeconds(5), false);
  }

  /** TLS uses the JVM trust store and endpoint identity checks. */
  public static OmCacheClient connect(String host, int port, Duration timeout, boolean tls)
      throws IOException {
    int ms = Math.toIntExact(timeout.toMillis());
    if (ms <= 0) throw new IllegalArgumentException("timeout must be at least 1 ms");
    Socket socket = tls ? SSLSocketFactory.getDefault().createSocket() : new Socket();
    try {
      socket.setTcpNoDelay(true);
      socket.connect(new InetSocketAddress(host, port), ms);
      socket.setSoTimeout(ms);
      if (socket instanceof SSLSocket secure) {
        var options = secure.getSSLParameters();
        options.setEndpointIdentificationAlgorithm("HTTPS");
        secure.setSSLParameters(options);
        secure.startHandshake();
      }
      return new OmCacheClient(socket, ms);
    } catch (IOException | RuntimeException e) {
      socket.close();
      throw e;
    }
  }

  private OmCacheClient(Socket socket, int timeoutMs) throws IOException {
    this.socket = socket;
    this.timeoutMs = timeoutMs;
    input = new BufferedInputStream(socket.getInputStream());
    output = new BufferedOutputStream(socket.getOutputStream());
  }

  private static byte[][] encodeArgs(String[] args) {
    byte[][] bytes = new byte[args.length][];
    for (int i = 0; i < args.length; i++) bytes[i] = args[i].getBytes(UTF_8);
    return bytes;
  }

  public Object command(String... args) throws IOException {
    return raw(encodeArgs(args));
  }

  public Object raw(byte[]... args) throws IOException {
    return pipelineRaw(Collections.singletonList(args)).getFirst();
  }

  /** Preserves RESP errors and nil replies at their corresponding indices. */
  public List<Object> pipeline(List<String[]> commands) throws IOException {
    return pipelineRaw(commands.stream().map(OmCacheClient::encodeArgs).toList());
  }

  public synchronized List<Object> pipelineRaw(List<byte[][]> commands) throws IOException {
    if (socket.isClosed()) throw new SocketException("Connection closed");
    if (commands.isEmpty() || commands.size() > 128)
      throw new IllegalArgumentException("Supply 1 to 128 commands");
    long size = 0;
    for (byte[][] args : commands) {
      if (args.length == 0) throw new IllegalArgumentException("Empty command");
      if (args.length > 4096) throw new IllegalArgumentException("Too many arguments");
      long frame = 16;
      for (byte[] arg : args) {
        if (arg.length > 1048576) throw new IllegalArgumentException("Argument exceeds 1 MiB");
        frame += arg.length + 16L;
      }
      if (frame > 2097152) throw new IllegalArgumentException("Request exceeds frame budget");
      size += frame;
    }
    if (size > 4194304) throw new IllegalArgumentException("Split pipeline into smaller batches");
    // Bound stalled writes as well as reads. Do not reuse an out-of-sync stream.
    var deadline = TIMER.schedule(this::close, timeoutMs, TimeUnit.MILLISECONDS);
    try {
      for (byte[][] args : commands) output.write(Resp.encode(args));
      output.flush();
      List<Object> replies = new ArrayList<>(commands.size());
      for (int i = 0; i < commands.size(); i++) replies.add(Resp.read(input));
      return replies;
    } catch (IOException | RuntimeException e) {
      close();
      throw e;
    } finally {
      deadline.cancel(false);
    }
  }

  /** Ordered within the asynchronous queue. Saturation fails immediately. */
  public CompletableFuture<Object> commandAsync(String... args) {
    String[] copy = args.clone();
    try {
      return CompletableFuture.supplyAsync(
          () -> {
            try {
              return command(copy);
            } catch (IOException e) {
              throw new CompletionException(e);
            }
          },
          async);
    } catch (RejectedExecutionException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  private static Object checked(Object response) throws IOException {
    if (response instanceof Resp.Error e) throw new IOException(e.message());
    return response;
  }

  public void auth(String user, String password) throws IOException {
    checked(user == null ? command("AUTH", password) : command("AUTH", user, password));
  }

  /** Caller-defined binary serialization, e.g. a trusted JSON mapper. */
  public interface Codec<T> {
    byte[] encode(T value) throws IOException;

    T decode(byte[] bytes) throws IOException;
  }

  public <T> void set(String key, T value, Codec<T> codec) throws IOException {
    checked(raw("SET".getBytes(UTF_8), key.getBytes(UTF_8), codec.encode(value)));
  }

  public <T> T get(String key, Codec<T> codec) throws IOException {
    byte[] value = (byte[]) checked(command("GET", key));
    return value == null ? null : codec.decode(value);
  }

  public void set(String key, String value) throws IOException {
    checked(command("SET", key, value));
  }

  public void set(String key, String value, Duration ttl) throws IOException {
    checked(command("SET", key, value, "PX", Long.toString(ttl.toMillis())));
  }

  public String get(String key) throws IOException {
    byte[] value = (byte[]) checked(command("GET", key));
    return value == null ? null : new String(value, UTF_8);
  }

  public boolean isClosed() {
    return socket.isClosed();
  }

  public void close() {
    async.shutdown();
    try {
      socket.close();
    } catch (IOException ignored) {
    }
  }
}
