package io.github.abdulmoueed6alvi.minisearch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Expected values come from MiniSearch 7.3.0 in Node.js. */
class MiniSearchTest {
    static Map<String, Object> book(int id, String title, String text, String category) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("title", title);
        m.put("text", text);
        m.put("category", category);
        return m;
    }

    static final List<Map<String, Object>> BOOKS = Arrays.asList(
        book(1, "Moby Dick", "Call me Ishmael. Some years ago...", "fiction"),
        book(2, "Zen and the Art of Motorcycle Maintenance", "I can see by my watch...", "fiction"),
        book(3, "Neuromancer", "The sky above the port was...", "fiction"),
        book(4, "Zen and the Art of Archery", "At first sight it must seem...", "non-fiction"));

    static Options<Map<String, Object>> bookOptions() {
        return Options.<Map<String, Object>>builder().fields("title", "text").storeFields("title", "category").build();
    }

    static MiniSearch<Map<String, Object>> books() {
        MiniSearch<Map<String, Object>> ms = new MiniSearch<>(bookOptions());
        ms.addAll(BOOKS);
        return ms;
    }

    static List<Object> ids(List<SearchResult> results) {
        List<Object> out = new ArrayList<>();
        for (SearchResult r : results) {
            out.add(r.id());
        }
        return out;
    }

    static String resource(String name) throws IOException {
        try (InputStream in = MiniSearchTest.class.getResourceAsStream("/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void searchesLikeMiniSearch() {
        List<SearchResult> results = books().search("zen art motorcycle");
        assertEquals(Arrays.asList(2, 4), ids(results));
        SearchResult first = results.get(0);
        assertEquals(9.926306505038868, first.score());
        assertEquals(Arrays.asList("zen", "art", "motorcycle"), first.terms());
        assertEquals(Arrays.asList("zen", "art", "motorcycle"), first.queryTerms());
        assertEquals(Arrays.asList("title"), first.match().get("motorcycle"));
        assertEquals("Zen and the Art of Motorcycle Maintenance", first.get("title"));
        assertEquals("fiction", first.get("category"));
        assertEquals(3.7144222958250506, results.get(1).score());
        assertEquals("{\"id\":2,\"score\":9.926306505038868,\"terms\":[\"zen\",\"art\",\"motorcycle\"],"
                + "\"queryTerms\":[\"zen\",\"art\",\"motorcycle\"],\"match\":{\"zen\":[\"title\"],\"art\":[\"title\"],"
                + "\"motorcycle\":[\"title\"]},\"title\":\"Zen and the Art of Motorcycle Maintenance\",\"category\":\"fiction\"}",
            JsonText.stringify(first.toMap()));
    }

    @Test
    void prefixAndFuzzy() {
        MiniSearch<Map<String, Object>> ms = books();
        List<SearchResult> prefix = ms.search("moto", SearchOptions.create().prefix(true));
        assertEquals(Arrays.asList(2), ids(prefix));
        assertEquals(0.48875116274311176, prefix.get(0).score());
        assertEquals(Arrays.asList("motorcycle"), prefix.get(0).terms());
        assertEquals(Arrays.asList("moto"), prefix.get(0).queryTerms());

        List<SearchResult> fuzzy = ms.search("ismael", SearchOptions.create().fuzzy(0.2));
        assertEquals(Arrays.asList(1), ids(fuzzy));
        assertEquals(0.7110964375550061, fuzzy.get(0).score());
        assertEquals(Arrays.asList("ishmael"), fuzzy.get(0).terms());
        assertTrue(ms.search("ismael").isEmpty());
    }

    @Test
    void boostFilterAndCombinations() {
        MiniSearch<Map<String, Object>> ms = books();
        List<SearchResult> boosted = ms.search("zen", SearchOptions.create().boost("title", 2));
        assertEquals(Arrays.asList(4, 2), ids(boosted));
        assertEquals(1.8572111479125253, boosted.get(0).score());
        assertEquals(1.7708318429146308, boosted.get(1).score());

        assertEquals(Arrays.asList(4), ids(ms.search("zen",
            SearchOptions.create().filter(r -> "non-fiction".equals(r.get("category"))))));

        List<SearchResult> combined = ms.search(Query.combine(SearchOptions.create().combineWith("AND"),
            Query.combine(SearchOptions.create().fields("title"), "zen"), "archery"));
        assertEquals(Arrays.asList(4), ids(combined));
        assertEquals(5.083123012938507, combined.get(0).score());

        assertEquals(Arrays.asList(2), ids(ms.search("zen archery",
            SearchOptions.create().combineWith(SearchOptions.CombineWith.AND_NOT))));
        assertEquals(Arrays.asList(1, 2, 3, 4), ids(ms.search(MiniSearch.wildcard())));
        assertEquals(Arrays.asList(1, 3), ids(ms.search(Query.combine(SearchOptions.create().combineWith("and_not"),
            Query.wildcard(), "zen"))));
    }

    @Test
    void autoSuggest() {
        List<Suggestion> s = books().autoSuggest("zen ar");
        assertEquals(2, s.size());
        assertEquals("zen archery art", s.get(0).suggestion());
        assertEquals(Arrays.asList("zen", "archery", "art"), s.get(0).terms());
        assertEquals(3.4865887997022256, s.get(0).score());
        assertEquals("zen art", s.get(1).suggestion());
        assertEquals(2.3745245166355278, s.get(1).score());
    }

    @Test
    void discardVacuumAndSave() throws IOException {
        MiniSearch<Map<String, Object>> ms = books();
        ms.discard(2);
        assertFalse(ms.has(2));
        assertEquals(1, ms.dirtCount());
        List<SearchResult> zen = ms.search("zen");
        assertEquals(Arrays.asList(4), ids(zen));
        assertEquals(1.2002252701327707, zen.get(0).score());
        ms.vacuum();
        assertEquals(0, ms.dirtCount());
        assertEquals(25, ms.termCount());
        assertEquals(3, ms.documentCount());
        // the same bytes as JSON.stringify(miniSearch) in JavaScript
        assertEquals(resource("books-index.json"), ms.toJSON());
    }

    @Test
    void loadsAnIndexSavedInJavaScript() throws IOException {
        String json = resource("books-index.json");
        MiniSearch<Map<String, Object>> ms = MiniSearch.loadJSON(json, bookOptions());
        assertEquals(3, ms.documentCount());
        assertEquals(Arrays.asList(4), ids(ms.search("zen")));
        assertEquals("Moby Dick", ms.getStoredFields(1).get("title"));
        assertNull(ms.getStoredFields(2));
        // loading inserts the terms in saved order, so saving again lists them in
        // reverse, in JavaScript too
        assertEquals(resource("books-index-reloaded.json"), ms.toJSON());
        ms.add(BOOKS.get(1));
        assertEquals(Arrays.asList(4, 2), ids(ms.search("zen")));
    }

    @Test
    void loadsSerializationVersion1() {
        String v1 = "{\"documentCount\":1,\"nextId\":1,\"documentIds\":{\"0\":\"a\"},\"fieldIds\":{\"text\":0},"
            + "\"fieldLength\":{\"0\":[2]},\"averageFieldLength\":[2],\"storedFields\":{},"
            + "\"index\":[[\"hello\",{\"0\":{\"ds\":{\"0\":1}}}],[\"world\",{\"0\":{\"ds\":{\"0\":1}}}]],\"serializationVersion\":1}";
        MiniSearch<Map<String, Object>> ms = MiniSearch.loadJSON(v1, Options.<Map<String, Object>>builder().fields("text").build());
        assertEquals(Arrays.asList("a"), ids(ms.search("world")));
        assertTrue(ms.toJSON().endsWith("\"index\":[[\"world\",{\"0\":{\"0\":1}}],[\"hello\",{\"0\":{\"0\":1}}]],\"serializationVersion\":2}"));
        MiniSearchException e = assertThrows(MiniSearchException.class, () -> MiniSearch.loadJSON(v1.replace("\"serializationVersion\":1",
            "\"serializationVersion\":3"), Options.<Map<String, Object>>builder().fields("text").build()));
        assertEquals("MiniSearch: cannot deserialize an index created with an incompatible version", e.getMessage());
    }

    @Test
    void errorsHaveMiniSearchMessages() {
        MiniSearch<Map<String, Object>> ms = books();
        assertEquals("MiniSearch: duplicate ID 1",
            assertThrows(MiniSearchException.class, () -> ms.add(BOOKS.get(0))).getMessage());
        assertEquals("MiniSearch: document does not have ID field \"id\"",
            assertThrows(MiniSearchException.class, () -> ms.add(new LinkedHashMap<>())).getMessage());
        assertEquals("MiniSearch: cannot discard document with ID 9: it is not in the index",
            assertThrows(MiniSearchException.class, () -> ms.discard(9)).getMessage());
        assertEquals("MiniSearch: cannot remove document with ID x: it is not in the index",
            assertThrows(MiniSearchException.class, () -> ms.remove(book(0, "", "", "").entrySet().stream()
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), e.getKey().equals("id") ? "x" : e.getValue()), Map::putAll))).getMessage());
        assertEquals("Invalid combination operator: xor",
            assertThrows(MiniSearchException.class, () -> ms.search("zen", SearchOptions.create().combineWith("xor"))).getMessage());
        assertEquals("MiniSearch: option \"fields\" must be provided",
            assertThrows(MiniSearchException.class, () -> Options.builder().build()).getMessage());
        assertEquals("MiniSearch: unknown option \"nope\"",
            assertThrows(MiniSearchException.class, () -> MiniSearch.getDefault("nope")).getMessage());
    }

    @Test
    void idsCompareLikeJavaScript() {
        MiniSearch<Map<String, Object>> ms = new MiniSearch<>(Options.<Map<String, Object>>builder().fields("text").build());
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("id", 1);
        a.put("text", "one");
        ms.add(a);
        assertTrue(ms.has(1));
        assertTrue(ms.has(1.0));
        assertTrue(ms.has(1L));
        assertFalse(ms.has("1"));
        Map<String, Object> b = new LinkedHashMap<>(a);
        b.put("id", "1");
        ms.add(b);
        assertEquals(2, ms.documentCount());
    }

    @Test
    void replaceAndRemove() {
        MiniSearch<Map<String, Object>> ms = books();
        ms.replace(book(3, "Count Zero", "Turner was hired...", "fiction"));
        assertTrue(ms.search("neuromancer").isEmpty());
        assertEquals(Arrays.asList(3), ids(ms.search("turner")));
        ms.remove(BOOKS.get(0));
        assertTrue(ms.search("ishmael").isEmpty());
        ms.removeAll(Arrays.asList(BOOKS.get(1), BOOKS.get(3)));
        assertEquals(1, ms.documentCount());
        ms.removeAll();
        assertEquals(0, ms.documentCount());
        assertEquals(0, ms.termCount());
        assertEquals(0, ms.dirtCount());
    }

    @Test
    void warnsWhenADocumentChangedBeforeRemoval() {
        List<String> warnings = new ArrayList<>();
        MiniSearch<Map<String, Object>> ms = new MiniSearch<>(Options.<Map<String, Object>>builder().fields("text")
            .logger((level, message, code) -> warnings.add(level + " " + code + " " + message)).build());
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", 1);
        doc.put("text", "old text");
        ms.add(doc);
        doc.put("text", "new");
        ms.remove(doc);
        assertEquals(Arrays.asList("warn version_conflict MiniSearch: document with ID 1 has changed before removal: "
            + "term \"new\" was not present in field \"text\". Removing a document after it has changed can corrupt the index!"), warnings);
    }

    public static final class Article {
        public final String slug;
        private final String body;

        Article(String slug, String body) {
            this.slug = slug;
            this.body = body;
        }

        public String getBody() {
            return body;
        }
    }

    @Test
    void readsFieldsOfPlainJavaObjects() {
        MiniSearch<Article> ms = new MiniSearch<>(Options.builder(Article.class).idField("slug").fields("body")
            .storeFields("body").build());
        ms.add(new Article("hello-world", "Hello, world!"));
        List<SearchResult> results = ms.search("world");
        assertEquals("hello-world", results.get(0).id());
        assertEquals("Hello, world!", results.get(0).get("body"));
    }

    @Test
    void customOptions() {
        MiniSearch<Map<String, Object>> ms = new MiniSearch<>(Options.<Map<String, Object>>builder()
            .fields("text")
            .tokenize((text, field) -> Arrays.asList(text.split("-")))
            .processTerm((term, field) -> term.length() < 3 ? null : term.toUpperCase())
            .searchOptions(SearchOptions.create().prefix(true))
            .build());
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", "x");
        doc.put("text", "an-apple-tree");
        ms.add(doc);
        assertEquals(2, ms.termCount()); // APPLE and TREE
        assertTrue(ms.search("an").isEmpty());
        assertEquals(Arrays.asList("APPLE"), ms.search("app").get(0).terms());
        assertTrue(ms.search("app", SearchOptions.create().prefix(false)).isEmpty());
    }

    @Test
    void defaults() {
        assertEquals("id", MiniSearch.getDefault("idField"));
        assertEquals(Boolean.TRUE, MiniSearch.getDefault("autoVacuum"));
        assertEquals(Arrays.asList("", "hello", "world", ""), MiniSearch.defaultTokenize(" hello, world!"));
        assertEquals(Arrays.asList("a", "b"), ((Functions.Tokenize) MiniSearch.getDefault("tokenize")).tokenize("a\u3000b", null));
        // final sigma, as JavaScript's toLowerCase does it
        assertEquals("\u03c3\u03bf\u03c6\u03bf\u03c2 \u03bf\u03b4\u03bf\u03c2", MiniSearch.defaultProcessTerm("\u03a3\u039f\u03a6\u039f\u03a3 \u039f\u0394\u039f\u03a3"));
        assertEquals("ασ\u0301β", MiniSearch.defaultProcessTerm("ΑΣ\u0301Β"));
        assertEquals("σ", MiniSearch.defaultProcessTerm("Σ"));
        assertEquals("i\u0307stanbul", MiniSearch.defaultProcessTerm("İstanbul"));
        assertEquals("ǆemal", MiniSearch.defaultProcessTerm("ǅemal"));
    }
}
