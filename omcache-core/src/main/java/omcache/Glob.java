package omcache;

/** Byte-oriented glob. No recursion, no regex engine. */
final class Glob {
  private final byte[] pattern;
  private int work = 4_000_000;

  Glob(byte[] pattern) {
    this.pattern = pattern;
  }

  boolean matches(byte[] key) {
    int p = 0, k = 0, star = -1, back = 0;
    while (k < key.length) {
      charge();
      if (p < pattern.length) {
        byte b = pattern[p++];
        if (b == '*') {
          star = p;
          back = k;
          continue;
        }
        if (b == '?') {
          k++;
          continue;
        }
        if (b == '[') {
          boolean negated = p < pattern.length && pattern[p] == '^';
          if (negated) p++;
          boolean match = false;
          while (p < pattern.length && pattern[p] != ']') {
            charge();
            int from = pattern[p++] & 255;
            if (from == 92 && p < pattern.length) from = pattern[p++] & 255;
            int to = from;
            if (p + 1 < pattern.length && pattern[p] == '-') {
              p++;
              to = pattern[p++] & 255;
            }
            int x = key[k] & 255;
            if (Math.min(from, to) <= x && x <= Math.max(from, to)) match = true;
          }
          if (p < pattern.length) p++;
          if (negated != match) {
            k++;
            continue;
          }
        } else {
          if (b == 92 && p < pattern.length) b = pattern[p++];
          if (b == key[k]) {
            k++;
            continue;
          }
        }
      }
      if (star < 0) return false;
      p = star;
      k = ++back;
    }
    while (p < pattern.length && pattern[p] == '*') {
      charge();
      p++;
    }
    return p == pattern.length;
  }

  private void charge() {
    if (--work < 0) throw new IllegalArgumentException("ERR pattern match budget exceeded");
  }
}
