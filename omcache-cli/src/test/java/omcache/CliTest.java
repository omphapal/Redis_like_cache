package omcache;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CliTest {
  @Test
  void handlesEmptyAndQuotedArguments() {
    assertArrayEquals(
        new String[] {"SET", "a b", "", "PX", "30000"}, Cli.split(" SET 'a b' \"\" PX 30000 "));
    assertArrayEquals(
        new String[] {"SET", "a", "Omkar Phapal"}, Cli.split("SET a \"Omkar Phapal\""));
    assertArrayEquals(new String[] {"GET", "a\"b"}, Cli.split("GET a\\\"b"));
    assertThrows(IllegalArgumentException.class, () -> Cli.split("SET x \"broken"));
  }

  @Test
  void binaryAndTerminalControlSafe() {
    assertEquals("{\"base64\":\"/w==\"}", Cli.format(new byte[] {-1}, true));
    assertEquals("\"\\u001b[31m\"", Cli.format("\033[31m", false));
    assertEquals("[\"OK\", null, 7]", Cli.format(new Object[] {"OK", null, 7L}, true));
    assertEquals("(nil)", Cli.format(null, false));
  }
}
