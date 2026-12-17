import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.jar.*;

/** Packages the tested classes and the exact Vite build without a bundler dependency. */
class Assemble {
  static final Path dist = Path.of("dist");

  public static void main(String[] args) throws Exception {
    Files.createDirectories(dist);
    if (!Files.exists(Path.of("studio/dist/index.html")))
      throw new IOException("Build Studio first");
    pack("client", "omcache.ClientProbe", "protocol", "client");
    pack("cli", "omcache.Cli", "protocol", "client", "cli");
    pack("server", "omcache.Server", "protocol", "core", "client", "cli", "embedded", "server");
    try (var out = Files.newBufferedWriter(dist.resolve("SHA256SUMS"))) {
      for (String name : List.of("server", "client", "cli")) {
        Path jar = dist.resolve("omcache-" + name + ".jar");
        out.write(
            HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)))
                + "  "
                + jar.getFileName()
                + "\n");
      }
    }
  }

  static void pack(String name, String main, String... modules) throws Exception {
    var m = new Manifest();
    m.getMainAttributes().putValue("Manifest-Version", "1.0");
    if (main != null) m.getMainAttributes().putValue("Main-Class", main);
    try (var jar =
        new JarOutputStream(Files.newOutputStream(dist.resolve("omcache-" + name + ".jar")), m)) {
      for (String module : modules) add(jar, Path.of("omcache-" + module, "target", "classes"), "");
      if (name.equals("server")) add(jar, Path.of("studio", "dist"), "studio/");
    }
  }

  static void add(JarOutputStream jar, Path dir, String prefix) throws Exception {
    try (var files = Files.walk(dir)) {
      for (Path f : files.filter(Files::isRegularFile).sorted().toList()) {
        String path = dir.relativize(f).toString().replace(File.separatorChar, '/');
        if (prefix.isEmpty() && !path.endsWith(".class")) continue;
        var entry = new JarEntry(prefix + path);
        entry.setTime(0);
        jar.putNextEntry(entry);
        Files.copy(f, jar);
        jar.closeEntry();
      }
    }
  }
}
