package io.github.abdulmoueed6alvi.minisearch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/**
 * Compares this library with MiniSearch 7.3.0, the JavaScript library it
 * ports. src/test/js/compat.mjs makes random scenarios (documents added,
 * removed, discarded and replaced, vacuums, saved and loaded indexes,
 * searches with random options, auto-suggest) and runs them in JavaScript;
 * this test runs the same scenarios in Java and compares every result, score,
 * warning and the saved index byte for byte. Skipped without node and
 * {@code npm ci} in src/test/js, unless MINISEARCH_REQUIRE_JS=1.
 * MINISEARCH_RANDOM_CASES and MINISEARCH_RANDOM_START pick the scenarios.
 */
class CompatTest {
    private static int env(String name, int fallback) {
        String v = System.getenv(name);
        return v == null || v.isEmpty() ? fallback : Integer.parseInt(v);
    }

    @Test
    void randomScenariosMatchMiniSearch() throws Exception {
        int count = env("MINISEARCH_RANDOM_CASES", 300);
        int start = env("MINISEARCH_RANDOM_START", 0);
        int done = 0;
        List<String> failures = new ArrayList<>();
        for (int from = start; from < start + count; from += 100) {
            int n = Math.min(100, start + count - from);
            String lines = Node.compat("", Integer.toString(from), Integer.toString(n));
            for (String line : lines.split("\n")) {
                if (line.isEmpty()) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> c = (Map<String, Object>) JsonText.parse(line);
                String expected = (String) c.get("expected");
                String actual;
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> scenario = (Map<String, Object>) c.get("scenario");
                    actual = Scenario.run(scenario);
                } catch (RuntimeException e) {
                    actual = "exception: " + e;
                }
                done++;
                if (!expected.equals(actual)) {
                    failures.add("seed " + c.get("seed") + ":\n  js:   " + expected + "\n  java: " + actual);
                }
            }
        }
        assertEquals(count, done);
        assertTrue(failures.isEmpty(), failures.size() + " of " + count + " scenarios differ, first:\n"
            + (failures.isEmpty() ? "" : failures.get(0)));
    }

    /** Runs one scenario from compat.mjs and writes the output as compat.mjs does. */
    static final class Scenario {
        private Scenario() {
        }

        static Functions.ProcessTerm processTerm(String name) {
            switch (name) {
                case "default":
                    return (t, f) -> MiniSearch.defaultProcessTerm(t);
                case "stem":
                    return (t, f) -> {
                        String l = MiniSearch.defaultProcessTerm(t);
                        return l.endsWith("s") ? l.substring(0, l.length() - 1) : l;
                    };
                case "multi":
                    return (t, f) -> t.length() > 3
                        ? Arrays.asList(MiniSearch.defaultProcessTerm(t), MiniSearch.defaultProcessTerm(t).substring(0, 3))
                        : MiniSearch.defaultProcessTerm(t);
                case "dropShort":
                    return (t, f) -> t.length() < 2 ? null : MiniSearch.defaultProcessTerm(t);
                default:
                    throw new IllegalArgumentException(name);
            }
        }

        static List<String> splitOnSpace(String text) {
            List<String> out = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == ' ') {
                    out.add(text.substring(start, i));
                    start = i + 1;
                }
            }
            out.add(text.substring(start));
            return out;
        }

        static boolean jsEquals(Object a, Object b) {
            if (a instanceof Number && b instanceof Number) {
                return ((Number) a).doubleValue() == ((Number) b).doubleValue();
            }
            return a == null ? b == null : a.equals(b);
        }

        @SuppressWarnings("unchecked")
        static SearchOptions searchOptions(Map<String, Object> o) {
            SearchOptions out = SearchOptions.create();
            for (Map.Entry<String, Object> e : o.entrySet()) {
                Object v = e.getValue();
                switch (e.getKey()) {
                    case "queries":
                        break;
                    case "prefix":
                        out = "last".equals(v) ? out.prefix((t, i, terms) -> i == terms.size() - 1) : out.prefix((Boolean) v);
                        break;
                    case "fuzzy":
                        if ("long".equals(v)) {
                            out = out.fuzzy((t, i, terms) -> t.length() > 4 ? 0.3 : 0);
                        } else if (v instanceof Boolean) {
                            out = out.fuzzy((Boolean) v);
                        } else {
                            out = out.fuzzy(((Number) v).doubleValue());
                        }
                        break;
                    case "maxFuzzy":
                        out = out.maxFuzzy(((Number) v).intValue());
                        break;
                    case "combineWith":
                        out = out.combineWith((String) v);
                        break;
                    case "fields":
                        out = out.fields((List<String>) v);
                        break;
                    case "boost":
                        out = out.boost((Map<String, Number>) v);
                        break;
                    case "weights": {
                        Map<String, Object> w = (Map<String, Object>) v;
                        if (w.containsKey("fuzzy") && w.containsKey("prefix")) {
                            out = out.weights(((Number) w.get("fuzzy")).doubleValue(), ((Number) w.get("prefix")).doubleValue());
                        } else if (w.containsKey("fuzzy")) {
                            out = out.fuzzyWeight(((Number) w.get("fuzzy")).doubleValue());
                        } else {
                            out = out.prefixWeight(((Number) w.get("prefix")).doubleValue());
                        }
                        break;
                    }
                    case "bm25": {
                        Map<String, Object> b = (Map<String, Object>) v;
                        out = out.bm25(new Bm25(((Number) b.get("k")).doubleValue(), ((Number) b.get("b")).doubleValue(),
                            ((Number) b.get("d")).doubleValue()));
                        break;
                    }
                    case "boostDocument": {
                        String field = (String) v;
                        out = out.boostDocument((id, term, stored) -> stored != null && stored.get(field) instanceof Number
                            ? ((Number) stored.get(field)).doubleValue() : 1);
                        break;
                    }
                    case "filter": {
                        List<Object> f = (List<Object>) v;
                        String kind = (String) f.get(0);
                        Predicate<SearchResult> p;
                        if (kind.equals("eq")) {
                            p = r -> jsEquals(r.toMap().get((String) f.get(1)), f.get(2));
                        } else if (kind.equals("idString")) {
                            p = r -> r.id() instanceof String;
                        } else {
                            double min = ((Number) f.get(1)).doubleValue();
                            p = r -> r.score() >= min;
                        }
                        out = out.filter(p);
                        break;
                    }
                    case "boostTerm":
                        out = out.boostTerm((t, i, terms) -> 1 + i * 0.5);
                        break;
                    case "processTerm":
                        out = out.processTerm(processTerm((String) v));
                        break;
                    default:
                        throw new IllegalArgumentException(e.getKey());
                }
            }
            return out;
        }

        @SuppressWarnings("unchecked")
        static Query query(Object q) {
            if ("*".equals(q)) {
                return Query.wildcard();
            }
            if (q instanceof String) {
                return Query.of((String) q);
            }
            Map<String, Object> m = (Map<String, Object>) q;
            List<Object> subs = new ArrayList<>();
            for (Object sub : (List<Object>) m.get("queries")) {
                subs.add(query(sub));
            }
            return Query.combine(searchOptions(m), subs);
        }

        static Map<String, Object> suggestion(Suggestion s) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("suggestion", s.suggestion());
            m.put("terms", s.terms());
            m.put("score", s.score());
            return m;
        }

        @SuppressWarnings("unchecked")
        static String run(Map<String, Object> scenario) {
            Map<String, Object> o = (Map<String, Object>) scenario.get("options");
            List<Object> log = new ArrayList<>();
            Options.Builder<Map<String, Object>> b = Options.<Map<String, Object>>builder()
                .fields((List<String>) o.get("fields"))
                .storeFields((List<String>) o.get("storeFields"))
                .logger((level, message, code) -> log.add(Arrays.asList(level, message, code)));
            Object av = o.get("autoVacuum");
            if (av instanceof Boolean) {
                b.autoVacuum((Boolean) av);
            } else {
                Map<String, Object> a = (Map<String, Object>) av;
                b.autoVacuum(new Options.AutoVacuum(((Number) a.get("minDirtCount")).intValue(),
                    ((Number) a.get("minDirtFactor")).doubleValue()));
            }
            if (o.get("processTerm") != null) {
                b.processTerm(processTerm((String) o.get("processTerm")));
            }
            if (o.get("tokenize") != null) {
                b.tokenize((text, field) -> splitOnSpace(text));
            }
            if (o.get("searchOptions") != null) {
                b.searchOptions(searchOptions((Map<String, Object>) o.get("searchOptions")));
            }
            if (o.get("autoSuggestOptions") != null) {
                b.autoSuggestOptions(searchOptions((Map<String, Object>) o.get("autoSuggestOptions")));
            }
            Options<Map<String, Object>> options = b.build();
            MiniSearch<Map<String, Object>> ms = new MiniSearch<>(options);
            List<Object> out = new ArrayList<>();
            for (Object item : (List<Object>) scenario.get("ops")) {
                Map<String, Object> op = (Map<String, Object>) item;
                try {
                    switch ((String) op.get("op")) {
                        case "add":
                            ms.add((Map<String, Object>) op.get("document"));
                            break;
                        case "addAll":
                            ms.addAll((List<Map<String, Object>>) op.get("documents"));
                            break;
                        case "remove":
                            ms.remove((Map<String, Object>) op.get("document"));
                            break;
                        case "discard":
                            ms.discard(op.get("id"));
                            break;
                        case "discardAll":
                            ms.discardAll((List<Object>) op.get("ids"));
                            break;
                        case "replace":
                            ms.replace((Map<String, Object>) op.get("document"));
                            break;
                        case "vacuum":
                            ms.vacuum();
                            break;
                        case "removeAll":
                            ms.removeAll();
                            break;
                        case "roundtrip":
                            ms = MiniSearch.loadJSON(ms.toJSON(), options);
                            break;
                        case "search": {
                            List<Object> results = new ArrayList<>();
                            for (SearchResult r : ms.search(query(op.get("query")), searchOptions((Map<String, Object>) op.get("options")))) {
                                results.add(r.toMap());
                            }
                            out.add(results);
                            break;
                        }
                        case "suggest": {
                            List<Object> results = new ArrayList<>();
                            for (Suggestion s : ms.autoSuggest((String) op.get("query"), searchOptions((Map<String, Object>) op.get("options")))) {
                                results.add(suggestion(s));
                            }
                            out.add(results);
                            break;
                        }
                        case "stored":
                            out.add(ms.getStoredFields(op.get("id")));
                            break;
                        default:
                            throw new IllegalArgumentException((String) op.get("op"));
                    }
                } catch (MiniSearchException e) {
                    Map<String, Object> err = new LinkedHashMap<>();
                    err.put("error", e.getMessage());
                    out.add(err);
                } catch (IllegalStateException e) {
                    Map<String, Object> err = new LinkedHashMap<>();
                    err.put("error", "corrupt index");
                    out.add(err);
                }
                out.add(Arrays.asList(ms.documentCount(), ms.dirtCount()));
            }
            List<Object> tokens = new ArrayList<>();
            List<Object> lower = new ArrayList<>();
            for (Object t : (List<Object>) scenario.get("texts")) {
                tokens.add(MiniSearch.defaultTokenize((String) t));
                lower.add(MiniSearch.defaultProcessTerm((String) t));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("out", out);
            result.put("log", log);
            result.put("tokens", tokens);
            result.put("lower", lower);
            result.put("termCount", ms.termCount());
            result.put("index", ms.toJSON());
            return JsonText.stringify(result);
        }
    }
}
