package io.github.abdulmoueed6alvi.minisearch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Cases from MiniSearch's SearchableMap.test.js. */
class RadixTreeTest {
    static RadixTree<Integer> tree(Object... pairs) {
        RadixTree<Integer> t = new RadixTree<>();
        for (int i = 0; i < pairs.length; i += 2) {
            t.set((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return t;
    }

    static List<String> entries(Iterator<Map.Entry<String, Integer>> it) {
        List<String> out = new ArrayList<>();
        while (it.hasNext()) {
            Map.Entry<String, Integer> e = it.next();
            out.add(e.getKey() + "=" + e.getValue());
        }
        return out;
    }

    @Test
    void basicOperations() {
        RadixTree<Integer> t = tree("summer", 1, "summit", 2, "sum", 3, "sun", 4, "zen", 5);
        assertEquals(5, t.size());
        assertEquals(3, t.get("sum"));
        assertTrue(t.has("summit"));
        assertFalse(t.has("summ"));
        assertNull(t.get("su"));
        assertEquals(Arrays.asList("zen=5", "sun=4", "sum=3", "summit=2", "summer=1"), entries(t.iterator()));
        List<String> prefixed = entries(t.atPrefix("summ").iterator());
        Collections.sort(prefixed);
        assertEquals(Arrays.asList("summer=1", "summit=2"), prefixed);
        assertEquals(Arrays.asList("sun=4"), entries(t.atPrefix("sun").iterator()));
        assertEquals(Collections.emptyList(), entries(t.atPrefix("x").iterator()));
        t.delete("summit");
        t.delete("sum");
        assertEquals(Arrays.asList("zen=5", "summer=1", "sun=4"), entries(t.iterator())); // as in JavaScript
    }

    @Test
    void fuzzyGet() {
        RadixTree<Integer> t = tree("summer", 1, "summit", 2, "sum", 3, "sun", 4, "zen", 5);
        Map<String, Object[]> found = t.fuzzyGet("sumer", 1);
        Map<String, Integer> distances = new LinkedHashMap<>();
        found.forEach((k, v) -> distances.put(k, (Integer) v[1]));
        assertEquals("{summer=1}", distances.toString());
        found = t.fuzzyGet("sum", 2);
        distances.clear();
        found.forEach((k, v) -> distances.put(k, (Integer) v[1]));
        assertEquals("{sum=0, sun=1}", distances.toString());
    }

    @Test
    void keepsIteratingIfAnEdgeIsSplitWhileIterating() {
        RadixTree<Integer> t = tree("long", 1, "other", 2);
        Iterator<Map.Entry<String, Integer>> it = t.iterator();
        List<String> seen = new ArrayList<>();
        Map.Entry<String, Integer> first = it.next();
        seen.add(first.getKey() + "=" + first.getValue());
        t.set("lost", 3); // splits "long" into "lo" + "ng"
        seen.addAll(entries(it));
        seen.remove("lost=3");
        Collections.sort(seen);
        assertEquals(Arrays.asList("long=1", "other=2"), seen);
    }

    @Test
    void keepsIteratingIfEdgesAreMergedWhileIterating() {
        RadixTree<Integer> t = tree("long", 1, "lost", 2, "other", 3);
        Iterator<Map.Entry<String, Integer>> it = t.iterator();
        List<String> seen = new ArrayList<>();
        Map.Entry<String, Integer> first = it.next();
        seen.add(first.getKey() + "=" + first.getValue());
        t.delete("lost"); // merges "lo" and "ng" into "long"
        seen.addAll(entries(it));
        Collections.sort(seen);
        assertEquals(Arrays.asList("long=1", "other=3"), seen);
    }

    @Test
    void skipsEntriesDeletedWhileIterating() {
        RadixTree<Integer> t = tree("long", 1, "lost", 2, "other", 3);
        Iterator<Map.Entry<String, Integer>> it = t.iterator();
        List<String> seen = new ArrayList<>();
        Map.Entry<String, Integer> first = it.next();
        seen.add(first.getKey() + "=" + first.getValue());
        t.delete("long");
        t.delete("lost");
        seen.addAll(entries(it));
        assertEquals(Arrays.asList("other=3"), seen);
    }
}
