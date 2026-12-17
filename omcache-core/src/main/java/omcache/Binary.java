package omcache;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/** Immutable by ownership: inputs crossing into the store are copied. */
final class Binary implements Comparable<Binary> {
  static final Binary EMPTY = new Binary(new byte[0]);
  private static final int FACTOR = ThreadLocalRandom.current().nextInt() | 0x10001;
  final byte[] data;
  private final int hash;

  Binary(byte[] data) {
    this.data = data;
    int h = data.length;
    for (byte b : data) h = h * FACTOR + b;
    hash = h ^ (h >>> 16);
  }

  Binary copy() {
    return new Binary(data.clone());
  }

  public int hashCode() {
    return hash;
  }

  public int compareTo(Binary b) {
    return Arrays.compareUnsigned(data, b.data);
  }

  public boolean equals(Object o) {
    return o instanceof Binary b && Arrays.equals(data, b.data);
  }

  public String toString() {
    return new String(data, StandardCharsets.UTF_8);
  }
}
