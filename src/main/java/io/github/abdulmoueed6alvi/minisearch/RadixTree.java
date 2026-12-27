package io.github.abdulmoueed6alvi.minisearch;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/**
 * A port of MiniSearch's SearchableMap: a radix tree from terms to values.
 * Nodes are insertion-ordered maps, changed in the same steps as in
 * JavaScript, so terms come out in the same order (which decides the order
 * of search results with equal scores and of the saved index).
 */
final class RadixTree<V> implements Iterable<Map.Entry<String, V>> {
    static final String LEAF = "";

    private final Map<String, Object> tree;
    private final String prefix;

    RadixTree() {
        this(new LinkedHashMap<>(), "");
    }

    private RadixTree(Map<String, Object> tree, String prefix) {
        this.tree = tree == null ? new LinkedHashMap<>() : tree;
        this.prefix = prefix;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> node, String key) {
        return (Map<String, Object>) node.get(key);
    }

    /** The terms that start with a prefix, as a view of this tree. */
    RadixTree<V> atPrefix(String newPrefix) {
        if (!newPrefix.startsWith(prefix)) {
            throw new MiniSearchException("Mismatched prefix");
        }
        List<Object[]> path = new ArrayList<>();
        Map<String, Object> node = trackDown(tree, newPrefix.substring(prefix.length()), path);
        if (node == null) {
            Object[] lastStep = path.get(path.size() - 1);
            @SuppressWarnings("unchecked")
            Map<String, Object> parent = (Map<String, Object>) lastStep[0];
            String key = (String) lastStep[1];
            for (String k : parent.keySet()) {
                if (!k.equals(LEAF) && k.startsWith(key)) {
                    Map<String, Object> sub = new LinkedHashMap<>();
                    sub.put(k.substring(key.length()), parent.get(k));
                    return new RadixTree<>(sub, newPrefix);
                }
            }
        }
        return new RadixTree<>(node, newPrefix);
    }

    void delete(String key) {
        remove(tree, key);
    }

    @SuppressWarnings("unchecked")
    V get(String key) {
        if (!prefix.isEmpty()) {
            if (!key.startsWith(prefix)) {
                return null;
            }
            key = key.substring(prefix.length());
        }
        Map<String, Object> node = lookup(tree, key);
        return node != null ? (V) node.get(LEAF) : null;
    }

    boolean has(String key) {
        if (!prefix.isEmpty()) {
            if (!key.startsWith(prefix)) {
                return false;
            }
            key = key.substring(prefix.length());
        }
        Map<String, Object> node = lookup(tree, key);
        return node != null && node.containsKey(LEAF);
    }

    void set(String key, V value) {
        createPath(tree, key).put(LEAF, value);
    }

    @SuppressWarnings("unchecked")
    V fetch(String key, Supplier<V> initial) {
        Map<String, Object> node = createPath(tree, key);
        V value = (V) node.get(LEAF);
        if (value == null) {
            value = initial.get();
            node.put(LEAF, value);
        }
        return value;
    }

    int size() {
        int n = 0;
        for (Iterator<Map.Entry<String, V>> it = iterator(); it.hasNext(); it.next()) {
            n++;
        }
        return n;
    }

    /** Terms within an edit distance of the key, in the order MiniSearch finds them. */
    @SuppressWarnings("unchecked")
    Map<String, Object[]> fuzzyGet(String query, int maxDistance) {
        Map<String, Object[]> results = new LinkedHashMap<>();
        int n = query.length() + 1;
        int m = n + maxDistance;
        // A Uint8Array in JavaScript: values wrap at 256.
        byte[] matrix = new byte[Math.max(0, m * n)];
        java.util.Arrays.fill(matrix, (byte) (maxDistance + 1));
        for (int j = 0; j < n; ++j) {
            matrix[j] = (byte) j;
        }
        for (int i = 1; i < m; ++i) {
            matrix[i * n] = (byte) i;
        }
        recurse(tree, query, maxDistance, results, matrix, 1, n, "");
        return results;
    }

    // As in JavaScript, reading past the end of the Uint8Array gives undefined,
    // which fails every comparison (NaN here), and the matrix stores values mod 256.
    private static double read(byte[] matrix, int index) {
        return index >= 0 && index < matrix.length ? matrix[index] & 0xFF : Double.NaN;
    }

    private static void recurse(Map<String, Object> node, String query, int maxDistance, Map<String, Object[]> results,
                                byte[] matrix, int m, int n, String prefix) {
        int offset = m * n;
        keys:
        for (String key : new ArrayList<>(node.keySet())) {
            if (key.equals(LEAF)) {
                double distance = read(matrix, offset - 1);
                if (distance <= maxDistance) {
                    results.put(prefix, new Object[] {node.get(key), (int) distance});
                }
            } else {
                int i = m;
                for (int pos = 0; pos < key.length(); ++pos, ++i) {
                    char c = key.charAt(pos);
                    int thisRowOffset = n * i;
                    int prevRowOffset = thisRowOffset - n;
                    double minDistance = read(matrix, thisRowOffset);
                    int jmin = Math.max(0, i - maxDistance - 1);
                    int jmax = Math.min(n - 1, i + maxDistance);
                    for (int j = jmin; j < jmax; ++j) {
                        int different = c != query.charAt(j) ? 1 : 0;
                        double rpl = read(matrix, prevRowOffset + j) + different;
                        double del = read(matrix, prevRowOffset + j + 1) + 1;
                        double ins = read(matrix, thisRowOffset + j) + 1;
                        double dist = Math.min(rpl, Math.min(del, ins));
                        int at = thisRowOffset + j + 1;
                        if (at < matrix.length) {
                            matrix[at] = Double.isNaN(dist) ? 0 : (byte) (long) dist;
                        }
                        if (dist < minDistance) {
                            minDistance = dist;
                        }
                    }
                    if (minDistance > maxDistance) {
                        continue keys;
                    }
                }
                recurse(child(node, key), query, maxDistance, results, matrix, i, n, prefix + key);
            }
        }
    }

    @Override
    public Iterator<Map.Entry<String, V>> iterator() {
        return new TreeIterator();
    }

    // -- the tree operations of SearchableMap.ts --------------------------------

    private static Map<String, Object> trackDown(Map<String, Object> tree, String key, List<Object[]> path) {
        while (true) {
            if (key.isEmpty() || tree == null) {
                return tree;
            }
            boolean found = false;
            for (String k : tree.keySet()) {
                if (!k.equals(LEAF) && key.startsWith(k)) {
                    path.add(new Object[] {tree, k});
                    Map<String, Object> next = child(tree, k);
                    key = key.substring(k.length());
                    tree = next;
                    found = true;
                    break;
                }
            }
            if (!found) {
                path.add(new Object[] {tree, key});
                return null;
            }
        }
    }

    private static Map<String, Object> lookup(Map<String, Object> tree, String key) {
        while (true) {
            if (key.isEmpty() || tree == null) {
                return tree;
            }
            Map<String, Object> next = null;
            for (String k : tree.keySet()) {
                if (!k.equals(LEAF) && key.startsWith(k)) {
                    next = child(tree, k);
                    key = key.substring(k.length());
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            tree = next;
        }
    }

    private static Map<String, Object> createPath(Map<String, Object> node, String key) {
        int keyLength = key.length();
        outer:
        for (int pos = 0; node != null && pos < keyLength; ) {
            for (String k : node.keySet()) {
                if (!k.equals(LEAF) && key.charAt(pos) == k.charAt(0)) {
                    int len = Math.min(keyLength - pos, k.length());
                    int offset = 1;
                    while (offset < len && key.charAt(pos + offset) == k.charAt(offset)) {
                        ++offset;
                    }
                    Map<String, Object> child = child(node, k);
                    if (offset == k.length()) {
                        node = child;
                    } else {
                        Map<String, Object> intermediate = new LinkedHashMap<>();
                        intermediate.put(k.substring(offset), child);
                        node.put(key.substring(pos, pos + offset), intermediate);
                        node.remove(k);
                        node = intermediate;
                    }
                    pos += offset;
                    continue outer;
                }
            }
            Map<String, Object> child = new LinkedHashMap<>();
            node.put(key.substring(pos), child);
            return child;
        }
        return node;
    }

    private static void remove(Map<String, Object> tree, String key) {
        List<Object[]> path = new ArrayList<>();
        Map<String, Object> node = trackDown(tree, key, path);
        if (node == null) {
            return;
        }
        node.remove(LEAF);
        if (node.isEmpty()) {
            cleanup(path, path.size());
        } else if (node.size() == 1) {
            Map.Entry<String, Object> only = node.entrySet().iterator().next();
            merge(path, path.size(), only.getKey(), only.getValue());
        }
    }

    @SuppressWarnings("unchecked")
    private static void cleanup(List<Object[]> path, int length) {
        if (length == 0) {
            return;
        }
        Object[] step = path.get(length - 1);
        Map<String, Object> node = (Map<String, Object>) step[0];
        node.remove((String) step[1]);
        if (node.isEmpty()) {
            cleanup(path, length - 1);
        } else if (node.size() == 1) {
            Map.Entry<String, Object> only = node.entrySet().iterator().next();
            if (!only.getKey().equals(LEAF)) {
                merge(path, length - 1, only.getKey(), only.getValue());
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void merge(List<Object[]> path, int length, String key, Object value) {
        if (length == 0) {
            return;
        }
        Object[] step = path.get(length - 1);
        Map<String, Object> node = (Map<String, Object>) step[0];
        String nodeKey = (String) step[1];
        node.put(nodeKey + key, value);
        node.remove(nodeKey);
    }

    // -- TreeIterator.ts ----------------------------------------------------------

    private static final class PathEntry {
        final Map<String, Object> node;
        final List<String> keys;

        PathEntry(Map<String, Object> node) {
            this.node = node;
            this.keys = new ArrayList<>(node.keySet());
        }

        String lastKey() {
            return keys.get(keys.size() - 1);
        }
    }

    private final class TreeIterator implements Iterator<Map.Entry<String, V>> {
        private final List<PathEntry> path = new ArrayList<>();
        private Map.Entry<String, V> pending;
        private boolean done;

        TreeIterator() {
            if (!tree.isEmpty()) {
                path.add(new PathEntry(tree));
            }
        }

        @Override
        public boolean hasNext() {
            if (pending == null && !done) {
                pending = advance();
                done = pending == null;
            }
            return pending != null;
        }

        @Override
        public Map.Entry<String, V> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            Map.Entry<String, V> value = pending;
            pending = null;
            return value;
        }

        private Map.Entry<String, V> advance() {
            Map.Entry<String, V> value = dive();
            backtrack();
            return value;
        }

        @SuppressWarnings("unchecked")
        private Map.Entry<String, V> dive() {
            while (!path.isEmpty()) {
                PathEntry top = path.get(path.size() - 1);
                String key = top.lastKey();
                if (key.equals(LEAF)) {
                    if (top.node.containsKey(LEAF)) {
                        return new java.util.AbstractMap.SimpleImmutableEntry<>(key(), (V) top.node.get(LEAF));
                    }
                } else {
                    Map<String, Object> c = child(top.node, key);
                    if (c == null) {
                        c = findSubtree(top.node, key);
                    }
                    if (c != null && !c.isEmpty()) {
                        path.add(new PathEntry(c));
                        continue;
                    }
                }
                backtrack();
            }
            return null;
        }

        private void backtrack() {
            while (!path.isEmpty()) {
                List<String> keys = path.get(path.size() - 1).keys;
                keys.remove(keys.size() - 1);
                if (!keys.isEmpty()) {
                    return;
                }
                path.remove(path.size() - 1);
            }
        }

        private String key() {
            StringBuilder out = new StringBuilder(prefix);
            for (PathEntry entry : path) {
                String k = entry.lastKey();
                if (!k.equals(LEAF)) {
                    out.append(k);
                }
            }
            return out.toString();
        }
    }

    private static Map<String, Object> findSubtree(Map<String, Object> node, String key) {
        for (String k : node.keySet()) {
            if (k.equals(LEAF)) {
                continue;
            }
            if (key.startsWith(k)) {
                Map<String, Object> c = child(node, k);
                return key.length() == k.length() ? c : findSubtree(c, key.substring(k.length()));
            }
            if (k.startsWith(key)) {
                Map<String, Object> subtree = new LinkedHashMap<>();
                subtree.put(k.substring(key.length()), node.get(k));
                return subtree;
            }
        }
        return null;
    }
}
