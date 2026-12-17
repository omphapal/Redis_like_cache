package omcache;

/** Separate chaining. Each mutation migrates at most four old buckets. */
final class Table<V> {
  private static final class Node<V> {
    final Binary key;
    V value;
    Node<V> next;

    Node(Binary key, V value, Node<V> next) {
      this.key = key;
      this.value = value;
      this.next = next;
    }
  }

  private Node<V>[] active = allocate(16), old;
  private int cursor, size;

  @SuppressWarnings("unchecked")
  private Node<V>[] allocate(int n) {
    return (Node<V>[]) new Node<?>[n];
  }

  private Node<V> find(Binary k, Node<V>[] table) {
    if (table != null)
      for (var p = table[k.hashCode() & (table.length - 1)]; p != null; p = p.next)
        if (p.key.equals(k)) return p;
    return null;
  }

  V get(Binary k) {
    var node = find(k, active);
    if (node == null) node = find(k, old);
    return node == null ? null : node.value;
  }

  private void migrate() {
    for (int i = 0; old != null && i < 4; i++) {
      var p = old[cursor];
      old[cursor++] = null;
      while (p != null) {
        var next = p.next;
        int idx = p.key.hashCode() & (active.length - 1);
        p.next = active[idx];
        active[idx] = p;
        p = next;
      }
      if (cursor == old.length) old = null;
    }
  }

  void put(Binary k, V v) {
    migrate();
    var node = find(k, active);
    if (node == null) node = find(k, old);
    if (node != null) {
      node.value = v;
      return;
    }
    if (++size > active.length * 3L / 4 && old == null) {
      old = active;
      active = allocate(old.length * 2);
      cursor = 0;
    }
    int i = k.hashCode() & (active.length - 1);
    active[i] = new Node<>(k, v, active[i]);
  }

  private boolean unlink(Binary k, Node<V>[] table) {
    if (table == null) return false;
    int i = k.hashCode() & (table.length - 1);
    Node<V> prev = null;
    for (var p = table[i]; p != null; p = p.next) {
      if (p.key.equals(k)) {
        if (prev == null) table[i] = p.next;
        else prev.next = p.next;
        return true;
      }
      prev = p;
    }
    return false;
  }

  void remove(Binary k) {
    migrate();
    if (unlink(k, active) || unlink(k, old)) size--;
  }
}
