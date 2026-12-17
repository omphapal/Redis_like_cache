package omcache;

/** Minimal read-only connection check for the executable SDK JAR. */
public final class ClientProbe {
  public static void main(String[] args) throws Exception {
    if (args.length > 1 || (args.length == 1 && args[0].equals("--help"))) {
      System.out.println("java -jar omcache-client.jar [port]");
      return;
    }
    int port = args.length == 0 ? 6380 : Integer.parseInt(args[0]);
    try (var client = OmCacheClient.connect("127.0.0.1", port)) {
      var reply = client.command("PING");
      if (!"PONG".equals(reply)) throw new java.io.IOException("PING failed. Use the CLI for AUTH.");
      System.out.println("PONG");
    }
  }
}
