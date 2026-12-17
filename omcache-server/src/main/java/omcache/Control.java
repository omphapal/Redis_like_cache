package omcache;

import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/** Stop only the instance explicitly started by the launcher in this directory. */
final class Control implements AutoCloseable {
  private final Path file;
  private final String handle;

  private static Path path(int port) {
    return Path.of(".omcache-" + port + ".run");
  }

  Control(int port) throws IOException {
    file = path(port);
    handle = ProcessHandle.current().pid() + " " + UUID.randomUUID();
    Files.writeString(file, handle, StandardOpenOption.CREATE_NEW);
  }

  static void stop(int port) throws Exception {
    Path file = path(port);
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 128)
      throw new IOException("No local launcher for this port");
    String text = Files.readString(file);
    if (!text.matches("[0-9]+ [0-9a-f-]{36}")) throw new IOException("Invalid launcher handle");
    long pid = Long.parseLong(text.split(" ")[0]);
    if (ProcessHandle.of(pid).isEmpty())
      throw new IOException("Stale launcher handle. Check the port before removing " + file);
    Path request = Path.of(file + "." + text.split(" ")[1] + ".stop");
    Files.createFile(request);
    for (int i = 0; i < 100; i++) {
      Thread.sleep(100);
      if (!Files.exists(file) || !text.equals(Files.readString(file))) {
        System.out.println("OmCache stopped.");
        return;
      }
    }
    throw new IOException("Still waiting for shutdown");
  }

  private Path request() {
    return Path.of(file + "." + handle.split(" ")[1] + ".stop");
  }

  boolean requested() {
    return Files.isRegularFile(request(), LinkOption.NOFOLLOW_LINKS);
  }

  public void close() throws IOException {
    Files.deleteIfExists(request());
    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
        && handle.equals(Files.readString(file))) Files.delete(file);
  }
}
