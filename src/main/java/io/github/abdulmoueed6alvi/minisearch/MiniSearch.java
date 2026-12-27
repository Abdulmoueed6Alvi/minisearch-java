package io.github.abdulmoueed6alvi.minisearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * In-memory full-text search with prefix search, fuzzy matching, field
 * boosting, auto-suggest and BM25+ ranking: a port of the JavaScript library
 * <a href="https://github.com/lucaong/minisearch">MiniSearch</a> 7.3.
 *
 * <p>Search results, scores and saved indexes are the same as MiniSearch's:
 * an index saved with {@link #toJSON()} loads in the browser with
 * {@code MiniSearch.loadJSON}, and one saved in JavaScript with
 * {@code JSON.stringify(miniSearch)} loads here with {@link #loadJSON}.
 *
 * <pre>{@code
 * MiniSearch<Map<String, Object>> search = new MiniSearch<>(Options.<Map<String, Object>>builder()
 *     .fields("title", "text").storeFields("title").build());
 * search.addAll(documents);
 * List<SearchResult> results = search.search("zen art", SearchOptions.create().prefix(true).fuzzy(0.2));
 * }</pre>
 *
 * <p>Not thread-safe: use one thread at a time, or lock around changes.
 *
 * @param <T> the document type
 */
public final class MiniSearch<T> {
    /** The version of the saved index format. */
    public static final int SERIALIZATION_VERSION = 2;

    private static final Object HOLE = new Object() {
        @Override
        public String toString() {
            return "<hole>";
        }
    };

    private static final SearchOptions DEFAULT_SEARCH_OPTIONS = SearchOptions.create()
        .combineWith("or").prefix(false).fuzzy(false).maxFuzzy(6)
        .boost(Collections.emptyMap()).weights(0.45, 0.375).bm25(Bm25.DEFAULT);
    private static final SearchOptions DEFAULT_AUTO_SUGGEST_OPTIONS = SearchOptions.create()
        .combineWith("and").prefix((term, i, terms) -> i == terms.size() - 1);

    private final Options<T> options;
    private final SearchOptions searchOptions;
    private final SearchOptions autoSuggestOptions;
    private Options.AutoVacuum autoVacuum;

    private RadixTree<Map<Integer, Map<Integer, Integer>>> index = new RadixTree<>();
    private int documentCount;
    private Map<Integer, Object> documentIds = new LinkedHashMap<>();
    private Map<Object, Integer> idToShortId = new HashMap<>();
    private Map<String, Integer> fieldIds = new LinkedHashMap<>();
    private Map<Integer, List<Object>> fieldLength = new LinkedHashMap<>();
    private List<Double> avgFieldLength = new ArrayList<>();
    private int nextId;
    private Map<Integer, Map<String, Object>> storedFields = new LinkedHashMap<>();
    private int dirtCount;

    /**
     * @param options how documents are indexed
     */
    public MiniSearch(Options<T> options) {
        if (options == null) {
            throw new MiniSearchException("MiniSearch: option \"fields\" must be provided");
        }
        this.options = options;
        this.autoVacuum = options.autoVacuum;
        this.searchOptions = DEFAULT_SEARCH_OPTIONS.merge(options.searchOptions);
        this.autoSuggestOptions = DEFAULT_AUTO_SUGGEST_OPTIONS.merge(options.autoSuggestOptions);
        for (int i = 0; i < options.fields.size(); i++) {
            fieldIds.put(options.fields.get(i), i);
        }
    }

    /** @return the query that matches every document; the same as {@link Query#wildcard()} */
    public static Query wildcard() {
        return Query.wildcard();
    }

    // -- adding and removing -------------------------------------------------------

    /**
     * Adds a document to the index.
     *
     * @param document the document
     * @throws MiniSearchException if it has no ID or its ID is already in the index
     */
    public void add(T document) {
        Object id = options.extractField.extract(document, options.idField);
        if (id == null) {
            throw new MiniSearchException("MiniSearch: document does not have ID field \"" + options.idField + "\"");
        }
        if (idToShortId.containsKey(idKey(id))) {
            throw new MiniSearchException("MiniSearch: duplicate ID " + Text.jsString(id));
        }
        int shortId = addDocumentId(id);
        saveStoredFields(shortId, document);
        for (String field : options.fields) {
            Object value = options.extractField.extract(document, field);
            if (value == null) {
                continue;
            }
            List<String> tokens = options.tokenize.tokenize(options.stringifyField.stringify(value, field), field);
            int fieldId = fieldIds.get(field);
            addFieldLength(shortId, fieldId, documentCount - 1, uniqueCount(tokens));
            for (String term : tokens) {
                forEachProcessed(options.processTerm.process(term, field), t -> addTerm(fieldId, shortId, t));
            }
        }
    }

    /**
     * Adds documents to the index.
     *
     * @param documents the documents
     */
    public void addAll(Iterable<? extends T> documents) {
        for (T document : documents) {
            add(document);
        }
    }

    /**
     * Removes a document. It must have the same content as when it was added;
     * use {@link #discard} when only the ID is known or the document changed.
     *
     * @param document the document
     * @throws MiniSearchException if it is not in the index
     */
    public void remove(T document) {
        Object id = options.extractField.extract(document, options.idField);
        if (id == null) {
            throw new MiniSearchException("MiniSearch: document does not have ID field \"" + options.idField + "\"");
        }
        Integer shortId = idToShortId.get(idKey(id));
        if (shortId == null) {
            throw new MiniSearchException("MiniSearch: cannot remove document with ID " + Text.jsString(id)
                + ": it is not in the index");
        }
        for (String field : options.fields) {
            Object value = options.extractField.extract(document, field);
            if (value == null) {
                continue;
            }
            List<String> tokens = options.tokenize.tokenize(options.stringifyField.stringify(value, field), field);
            int fieldId = fieldIds.get(field);
            removeFieldLength(fieldId, documentCount, uniqueCount(tokens));
            for (String term : tokens) {
                int sid = shortId;
                forEachProcessed(options.processTerm.process(term, field), t -> removeTerm(fieldId, sid, t));
            }
        }
        storedFields.remove(shortId);
        documentIds.remove(shortId);
        idToShortId.remove(idKey(id));
        fieldLength.remove(shortId);
        documentCount -= 1;
    }

    /** Removes every document. */
    public void removeAll() {
        index = new RadixTree<>();
        documentCount = 0;
        documentIds = new LinkedHashMap<>();
        idToShortId = new HashMap<>();
        fieldLength = new LinkedHashMap<>();
        avgFieldLength = new ArrayList<>();
        storedFields = new LinkedHashMap<>();
        nextId = 0;
        dirtCount = 0;
    }

    /**
     * Removes the given documents, as {@link #remove} does.
     *
     * @param documents the documents
     */
    public void removeAll(Iterable<? extends T> documents) {
        if (documents == null) {
            throw new MiniSearchException("Expected documents to be present. Omit the argument to remove all documents.");
        }
        for (T document : documents) {
            remove(document);
        }
    }

    /**
     * Removes a document by its ID. The index keeps its terms until they are
     * found by a search or cleaned up by {@link #vacuum()}, which runs by itself
     * once enough documents are discarded (see {@link Options.AutoVacuum}).
     *
     * @param id the document ID
     * @throws MiniSearchException if it is not in the index
     */
    public void discard(Object id) {
        Integer shortId = idToShortId.get(idKey(id));
        if (shortId == null) {
            throw new MiniSearchException("MiniSearch: cannot discard document with ID " + Text.jsString(id)
                + ": it is not in the index");
        }
        idToShortId.remove(idKey(id));
        documentIds.remove(shortId);
        storedFields.remove(shortId);
        List<Object> lengths = fieldLength.get(shortId);
        if (lengths != null) {
            for (int fieldId = 0; fieldId < lengths.size(); fieldId++) {
                Object length = lengths.get(fieldId);
                if (length != HOLE) {
                    removeFieldLength(fieldId, documentCount, length);
                }
            }
        }
        fieldLength.remove(shortId);
        documentCount -= 1;
        dirtCount += 1;
        maybeAutoVacuum();
    }

    /**
     * Discards documents by their IDs, then vacuums once if needed.
     *
     * @param ids the document IDs
     */
    public void discardAll(Iterable<?> ids) {
        Options.AutoVacuum saved = autoVacuum;
        try {
            autoVacuum = null;
            for (Object id : ids) {
                discard(id);
            }
        } finally {
            autoVacuum = saved;
        }
        maybeAutoVacuum();
    }

    /**
     * Replaces the document that has the same ID with this version.
     *
     * @param updatedDocument the new version
     */
    public void replace(T updatedDocument) {
        discard(options.extractField.extract(updatedDocument, options.idField));
        add(updatedDocument);
    }

    // -- vacuuming -------------------------------------------------------------------

    /**
     * Removes the terms of discarded documents from the index now. In Java this
     * runs at once; MiniSearch runs it in batches in the background.
     */
    public void vacuum() {
        performVacuuming();
    }

    /** @return false: vacuuming runs at once in Java */
    public boolean isVacuuming() {
        return false;
    }

    /** @return the number of discarded documents whose terms are still in the index */
    public int dirtCount() {
        return dirtCount;
    }

    /** @return the share of the index taken by discarded documents, from 0 to 1 */
    public double dirtFactor() {
        return dirtCount / (double) (1 + documentCount + dirtCount);
    }

    private void maybeAutoVacuum() {
        if (autoVacuum == null) {
            return;
        }
        int minCount = autoVacuum.minDirtCount != 0 ? autoVacuum.minDirtCount : Options.AutoVacuum.DEFAULT.minDirtCount;
        double minFactor = autoVacuum.minDirtFactor != 0 && !Double.isNaN(autoVacuum.minDirtFactor)
            ? autoVacuum.minDirtFactor : Options.AutoVacuum.DEFAULT.minDirtFactor;
        if (dirtCount >= minCount && dirtFactor() >= minFactor) {
            performVacuuming();
        }
    }

    private void performVacuuming() {
        int initialDirtCount = dirtCount;
        for (Map.Entry<String, Map<Integer, Map<Integer, Integer>>> entry : index) {
            Map<Integer, Map<Integer, Integer>> fieldsData = entry.getValue();
            for (Map.Entry<Integer, Map<Integer, Integer>> fe : new ArrayList<>(fieldsData.entrySet())) {
                Map<Integer, Integer> fieldIndex = fe.getValue();
                for (Integer shortId : new ArrayList<>(fieldIndex.keySet())) {
                    if (documentIds.containsKey(shortId)) {
                        continue;
                    }
                    if (fieldIndex.size() <= 1) {
                        fieldsData.remove(fe.getKey());
                    } else {
                        fieldIndex.remove(shortId);
                    }
                }
            }
            if (index.get(entry.getKey()).isEmpty()) {
                index.delete(entry.getKey());
            }
        }
        dirtCount -= initialDirtCount;
    }

    // -- inspecting ------------------------------------------------------------------

    /**
     * @param id a document ID
     * @return whether a document with this ID is in the index
     */
    public boolean has(Object id) {
        return idToShortId.containsKey(idKey(id));
    }

    /**
     * @param id a document ID
     * @return the document's stored fields, or null when it is not in the index
     *     or has none stored
     */
    public Map<String, Object> getStoredFields(Object id) {
        Integer shortId = idToShortId.get(idKey(id));
        if (shortId == null) {
            return null;
        }
        Map<String, Object> stored = storedFields.get(shortId);
        return stored == null ? null : ordered(stored);
    }

    /** @return the number of documents in the index */
    public int documentCount() {
        return documentCount;
    }

    /** @return the number of distinct terms in the index */
    public int termCount() {
        return index.size();
    }

    /**
     * The default value of an option, as {@code MiniSearch.getDefault} gives it:
     * "idField", "extractField", "stringifyField", "tokenize", "processTerm",
     * "storeFields", "logger", "autoVacuum", "fields" or "searchOptions".
     *
     * @param optionName the option's name
     * @return its default value (a String, a {@link Functions} type, a List, a Boolean or null)
     */
    public static Object getDefault(String optionName) {
        switch (optionName) {
            case "idField":
                return "id";
            case "extractField":
                return (Functions.ExtractField<Object>) Defaults::extractField;
            case "stringifyField":
                return (Functions.StringifyField) Defaults::stringifyField;
            case "tokenize":
                return (Functions.Tokenize) Defaults::tokenize;
            case "processTerm":
                return (Functions.ProcessTerm) Defaults::processTerm;
            case "storeFields":
                return Collections.emptyList();
            case "logger":
                return (Functions.Logger) Defaults::log;
            case "autoVacuum":
                return Boolean.TRUE;
            case "fields":
            case "searchOptions":
                return null;
            default:
                throw new MiniSearchException("MiniSearch: unknown option \"" + optionName + "\"");
        }
    }

    /**
     * MiniSearch's default tokenizer: splits on spaces, newlines and Unicode punctuation.
     *
     * @param text the text
     * @return the terms
     */
    public static List<String> defaultTokenize(String text) {
        return Text.tokenize(text);
    }

    /**
     * MiniSearch's default term processor: JavaScript's toLowerCase.
     *
     * @param term the term
     * @return the term in lowercase
     */
    public static String defaultProcessTerm(String term) {
        return Text.toLowerCase(term);
    }

    // -- searching -------------------------------------------------------------------

    /**
     * @param query the query text
     * @return the matching documents, best first
     */
    public List<SearchResult> search(String query) {
        return search(Query.of(query), SearchOptions.create());
    }

    /**
     * @param query the query text
     * @param options options for this search
     * @return the matching documents, best first
     */
    public List<SearchResult> search(String query, SearchOptions options) {
        return search(Query.of(query), options);
    }

    /**
     * @param query a query
     * @return the matching documents, best first
     */
    public List<SearchResult> search(Query query) {
        return search(query, SearchOptions.create());
    }

    /**
     * Searches the index.
     *
     * @param query a query: text, the wildcard or a combination
     * @param options options for this search, over the index's default search options
     * @return the matching documents, best first
     */
    @SuppressWarnings("unchecked")
    public List<SearchResult> search(Query query, SearchOptions options) {
        if (options == null) {
            options = SearchOptions.create();
        }
        SearchOptions withDefaults = searchOptions.merge(options);
        Map<Integer, Raw> rawResults = executeQuery(query, options);
        Predicate<SearchResult> filter = (Predicate<SearchResult>) withDefaults.get("filter");
        List<SearchResult> results = new ArrayList<>();
        for (Map.Entry<Integer, Raw> e : rawResults.entrySet()) {
            SearchResult result = makeResult(e.getKey(), e.getValue());
            if (filter == null || filter.test(result)) {
                results.add(result);
            }
        }
        if (query.isWildcard() && withDefaults.get("boostDocument") == null) {
            return results;
        }
        return sortByScore(results, SearchResult::score);
    }

    /**
     * @param query what the user has typed so far
     * @return suggested queries, best first
     */
    public List<Suggestion> autoSuggest(String query) {
        return autoSuggest(query, SearchOptions.create());
    }

    /**
     * Suggests complete queries for what the user has typed so far. By default
     * every term must match and the last term is a prefix.
     *
     * @param query what the user has typed so far
     * @param options options for the search, over the auto-suggest defaults
     * @return suggested queries, best first
     */
    public List<Suggestion> autoSuggest(String query, SearchOptions options) {
        SearchOptions merged = autoSuggestOptions.merge(options);
        Map<String, Object[]> suggestions = new LinkedHashMap<>();
        for (SearchResult result : search(query, merged)) {
            String phrase = String.join(" ", result.terms());
            Object[] s = suggestions.get(phrase);
            if (s != null) {
                s[0] = (Double) s[0] + result.score();
                s[2] = (Integer) s[2] + 1;
            } else {
                suggestions.put(phrase, new Object[] {result.score(), result.terms(), 1});
            }
        }
        List<Suggestion> results = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : suggestions.entrySet()) {
            @SuppressWarnings("unchecked")
            List<String> terms = (List<String>) e.getValue()[1];
            results.add(new Suggestion(e.getKey(), terms, (Double) e.getValue()[0] / (Integer) e.getValue()[2]));
        }
        return sortByScore(results, Suggestion::score);
    }

    private static final class Raw {
        double score;
        List<String> terms;
        Map<String, List<String>> match;

        Raw(double score, List<String> terms, Map<String, List<String>> match) {
            this.score = score;
            this.terms = terms;
            this.match = match;
        }
    }

    private static final class QuerySpec {
        final String term;
        final double fuzzy;
        final boolean prefix;
        final double termBoost;

        QuerySpec(String term, double fuzzy, boolean prefix, double termBoost) {
            this.term = term;
            this.fuzzy = fuzzy;
            this.prefix = prefix;
            this.termBoost = termBoost;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Integer, Raw> executeQuery(Query query, SearchOptions callOptions) {
        if (query.isWildcard()) {
            return executeWildcardQuery(callOptions);
        }
        if (query instanceof Query.Combination) {
            Query.Combination c = (Query.Combination) query;
            SearchOptions opts = callOptions.with("filter", null).merge(c.options);
            List<Map<Integer, Raw>> results = new ArrayList<>();
            for (Query sub : c.queries) {
                results.add(executeQuery(sub, opts));
            }
            Map<Integer, Raw> combined = combineResults(results, (String) opts.get("combineWith"));
            Predicate<SearchResult> filter = (Predicate<SearchResult>) opts.get("filter");
            if (filter != null) {
                for (Integer docId : new ArrayList<>(combined.keySet())) {
                    if (!filter.test(makeResult(docId, combined.get(docId)))) {
                        combined.remove(docId);
                    }
                }
            }
            return combined;
        }
        String text = ((Query.Text) query).text;
        SearchOptions opts = SearchOptions.create().tokenize(options.tokenize).processTerm(options.processTerm)
            .merge(searchOptions).merge(callOptions);
        Functions.Tokenize tokenize = (Functions.Tokenize) opts.get("tokenize");
        Functions.ProcessTerm processTerm = (Functions.ProcessTerm) opts.get("processTerm");
        List<String> terms = new ArrayList<>();
        for (String token : tokenize.tokenize(text, null)) {
            Object processed = processTerm.process(token, null);
            if (processed instanceof Collection || (processed != null && processed.getClass().isArray())) {
                for (Object t : Text.items(processed)) {
                    if (truthy(t)) {
                        terms.add((String) t);
                    }
                }
            } else if (truthy(processed)) {
                terms.add((String) processed);
            }
        }
        List<Map<Integer, Raw>> results = new ArrayList<>();
        for (int i = 0; i < terms.size(); i++) {
            results.add(executeQuerySpec(querySpec(opts, terms.get(i), i, terms), opts));
        }
        return combineResults(results, (String) opts.get("combineWith"));
    }

    private static boolean truthy(Object v) {
        return v != null && !Boolean.FALSE.equals(v) && !"".equals(v);
    }

    private static QuerySpec querySpec(SearchOptions opts, String term, int i, List<String> terms) {
        Object fuzzyOption = opts.get("fuzzy");
        double fuzzy;
        if (fuzzyOption instanceof Functions.TermNumber) {
            fuzzy = ((Functions.TermNumber) fuzzyOption).apply(term, i, terms);
        } else if (Boolean.TRUE.equals(fuzzyOption)) {
            fuzzy = 0.2;
        } else if (fuzzyOption instanceof Number) {
            fuzzy = ((Number) fuzzyOption).doubleValue();
        } else {
            fuzzy = 0;
        }
        Object prefixOption = opts.get("prefix");
        boolean prefix = prefixOption instanceof Functions.TermPredicate
            ? ((Functions.TermPredicate) prefixOption).test(term, i, terms)
            : Boolean.TRUE.equals(prefixOption);
        Object boostTerm = opts.get("boostTerm");
        double termBoost = boostTerm instanceof Functions.TermNumber ? ((Functions.TermNumber) boostTerm).apply(term, i, terms) : 1;
        return new QuerySpec(term, fuzzy, prefix, termBoost);
    }

    @SuppressWarnings("unchecked")
    private Map<Integer, Raw> executeQuerySpec(QuerySpec query, SearchOptions callOptions) {
        SearchOptions opts = searchOptions.merge(callOptions);
        Map<String, Double> boostOption = (Map<String, Double>) opts.get("boost");
        Object fieldsOption = opts.get("fields");
        List<String> fields = fieldsOption != null ? (List<String>) fieldsOption : options.fields;
        Map<String, Double> raw = new LinkedHashMap<>();
        for (String field : fields) {
            Double b = boostOption == null ? null : boostOption.get(field);
            raw.put(field, b == null || b == 0 || b.isNaN() ? 1.0 : b);
        }
        Map<String, Double> boosts = new LinkedHashMap<>();
        for (String k : JsonText.order(raw.keySet())) {
            boosts.put(k, raw.get(k));
        }
        Functions.BoostDocument boostDocument = (Functions.BoostDocument) opts.get("boostDocument");
        Double[] weights = (Double[]) opts.get("weights");
        double fuzzyWeight = weights != null && weights[0] != null ? weights[0] : 0.45;
        double prefixWeight = weights != null && weights[1] != null ? weights[1] : 0.375;
        Object maxFuzzyOption = opts.get("maxFuzzy");
        int maxFuzzy = maxFuzzyOption != null ? (Integer) maxFuzzyOption : 6;
        Bm25 bm25 = (Bm25) opts.get("bm25");
        if (bm25 == null) {
            bm25 = Bm25.DEFAULT;
        }

        Map<Integer, Map<Integer, Integer>> data = index.get(query.term);
        Map<Integer, Raw> results = termResults(query.term, query.term, 1, query.termBoost, data, boosts, boostDocument, bm25,
            new LinkedHashMap<>());

        RadixTree<Map<Integer, Map<Integer, Integer>>> prefixMatches = null;
        Map<String, Object[]> fuzzyMatches = null;
        if (query.prefix) {
            prefixMatches = index.atPrefix(query.term);
        }
        if (query.fuzzy != 0 && !Double.isNaN(query.fuzzy)) {
            double maxDistance = query.fuzzy < 1
                ? Math.min(maxFuzzy, Math.round(query.term.length() * query.fuzzy))
                : query.fuzzy;
            if (maxDistance > 0) {
                fuzzyMatches = index.fuzzyGet(query.term, (int) maxDistance);
            }
        }
        if (prefixMatches != null) {
            for (Iterator<Map.Entry<String, Map<Integer, Map<Integer, Integer>>>> it = prefixMatches.iterator(); it.hasNext(); ) {
                Map.Entry<String, Map<Integer, Map<Integer, Integer>>> e = it.next();
                String term = e.getKey();
                int distance = term.length() - query.term.length();
                if (distance == 0) {
                    continue;
                }
                if (fuzzyMatches != null) {
                    fuzzyMatches.remove(term);
                }
                double weight = prefixWeight * term.length() / (term.length() + 0.3 * distance);
                termResults(query.term, term, weight, query.termBoost, e.getValue(), boosts, boostDocument, bm25, results);
            }
        }
        if (fuzzyMatches != null) {
            for (String term : new ArrayList<>(fuzzyMatches.keySet())) {
                Object[] match = fuzzyMatches.get(term);
                int distance = (Integer) match[1];
                if (distance == 0) {
                    continue;
                }
                double weight = fuzzyWeight * term.length() / (term.length() + distance);
                termResults(query.term, term, weight, query.termBoost, (Map<Integer, Map<Integer, Integer>>) match[0], boosts,
                    boostDocument, bm25, results);
            }
        }
        return results;
    }

    private Map<Integer, Raw> executeWildcardQuery(SearchOptions callOptions) {
        Map<Integer, Raw> results = new LinkedHashMap<>();
        SearchOptions opts = searchOptions.merge(callOptions);
        Functions.BoostDocument boostDocument = (Functions.BoostDocument) opts.get("boostDocument");
        for (Map.Entry<Integer, Object> e : documentIds.entrySet()) {
            double score = boostDocument != null
                ? boostDocument.boost(e.getValue(), "", storedView(storedFields.get(e.getKey())))
                : 1;
            results.put(e.getKey(), new Raw(score, new ArrayList<>(), new LinkedHashMap<>()));
        }
        return results;
    }

    private static Map<Integer, Raw> combineResults(List<Map<Integer, Raw>> results, String combineWith) {
        if (results.isEmpty()) {
            return new LinkedHashMap<>();
        }
        if (combineWith == null) {
            combineWith = "or";
        }
        String operator = Text.toLowerCase(combineWith);
        if (!operator.equals("or") && !operator.equals("and") && !operator.equals("and_not")) {
            throw new MiniSearchException("Invalid combination operator: " + combineWith);
        }
        Map<Integer, Raw> a = results.get(0);
        for (int i = 1; i < results.size(); i++) {
            Map<Integer, Raw> b = results.get(i);
            switch (operator) {
                case "or":
                    for (Map.Entry<Integer, Raw> e : b.entrySet()) {
                        Raw existing = a.get(e.getKey());
                        if (existing == null) {
                            a.put(e.getKey(), e.getValue());
                        } else {
                            Raw other = e.getValue();
                            existing.score = existing.score + other.score;
                            existing.match.putAll(other.match);
                            assignUniqueTerms(existing.terms, other.terms);
                        }
                    }
                    break;
                case "and":
                    Map<Integer, Raw> combined = new LinkedHashMap<>();
                    for (Map.Entry<Integer, Raw> e : b.entrySet()) {
                        Raw existing = a.get(e.getKey());
                        if (existing == null) {
                            continue;
                        }
                        Raw other = e.getValue();
                        assignUniqueTerms(existing.terms, other.terms);
                        existing.match.putAll(other.match);
                        combined.put(e.getKey(), new Raw(existing.score + other.score, existing.terms, existing.match));
                    }
                    a = combined;
                    break;
                default:
                    for (Integer docId : b.keySet()) {
                        a.remove(docId);
                    }
            }
        }
        return a;
    }

    private static void assignUniqueTerms(List<String> target, List<String> source) {
        for (String term : source) {
            if (!target.contains(term)) {
                target.add(term);
            }
        }
    }

    private Map<Integer, Raw> termResults(String sourceTerm, String derivedTerm, double termWeight, double termBoost,
                                          Map<Integer, Map<Integer, Integer>> fieldTermData, Map<String, Double> fieldBoosts,
                                          Functions.BoostDocument boostDocument, Bm25 bm25, Map<Integer, Raw> results) {
        if (fieldTermData == null) {
            return results;
        }
        for (Map.Entry<String, Double> fb : fieldBoosts.entrySet()) {
            String field = fb.getKey();
            double fieldBoost = fb.getValue();
            Integer fieldId = fieldIds.get(field);
            Map<Integer, Integer> fieldTermFreqs = fieldId == null ? null : fieldTermData.get(fieldId);
            if (fieldTermFreqs == null) {
                continue;
            }
            int matchingFields;
            if (dirtCount == 0) {
                matchingFields = fieldTermFreqs.size();
            } else {
                matchingFields = 0;
                for (Integer docId : new ArrayList<>(fieldTermFreqs.keySet())) {
                    if (documentIds.containsKey(docId)) {
                        matchingFields += 1;
                    } else {
                        removeTerm(fieldId, docId, derivedTerm);
                        fieldTermFreqs.remove(docId);
                    }
                }
            }
            double avg = avgAt(fieldId);
            for (Map.Entry<Integer, Integer> e : fieldTermFreqs.entrySet()) {
                Integer docId = e.getKey();
                double docBoost = boostDocument != null
                    ? boostDocument.boost(documentIds.get(docId), derivedTerm, storedView(storedFields.get(docId)))
                    : 1;
                if (docBoost == 0 || Double.isNaN(docBoost)) {
                    continue;
                }
                double termFreq = e.getValue();
                List<Object> lengths = fieldLength.get(docId);
                if (lengths == null) {
                    // MiniSearch fails here too, with a TypeError
                    throw new IllegalStateException("MiniSearch: the index is corrupt: term \"" + derivedTerm
                        + "\" belongs to a document that is not in the index (was a document removed after it changed?)");
                }
                double length = lengthAt(lengths, fieldId);
                double rawScore = bm25Score(termFreq, matchingFields, documentCount, length, avg, bm25);
                double weightedScore = termWeight * termBoost * fieldBoost * docBoost * rawScore;
                Raw result = results.get(docId);
                if (result != null) {
                    result.score += weightedScore;
                    if (!result.terms.contains(sourceTerm)) {
                        result.terms.add(sourceTerm);
                    }
                    List<String> match = result.match.get(derivedTerm);
                    if (match != null) {
                        match.add(field);
                    } else {
                        List<String> list = new ArrayList<>();
                        list.add(field);
                        result.match.put(derivedTerm, list);
                    }
                } else {
                    List<String> terms = new ArrayList<>();
                    terms.add(sourceTerm);
                    Map<String, List<String>> match = new LinkedHashMap<>();
                    List<String> list = new ArrayList<>();
                    list.add(field);
                    match.put(derivedTerm, list);
                    results.put(docId, new Raw(weightedScore, terms, match));
                }
            }
        }
        return results;
    }

    private static double bm25Score(double termFreq, double matchingCount, double totalCount, double fieldLength,
                                    double avgFieldLength, Bm25 p) {
        double k = p.k();
        double b = p.b();
        double d = p.d();
        double invDocFreq = StrictMath.log(1 + (totalCount - matchingCount + 0.5) / (matchingCount + 0.5));
        return invDocFreq * (d + termFreq * (k + 1) / (termFreq + k * (1 - b + b * fieldLength / avgFieldLength)));
    }

    private SearchResult makeResult(int docId, Raw raw) {
        int quality = raw.terms.isEmpty() ? 1 : raw.terms.size();
        Map<String, List<String>> match = new LinkedHashMap<>();
        for (String k : JsonText.order(raw.match.keySet())) {
            match.put(k, Collections.unmodifiableList(new ArrayList<>(raw.match.get(k))));
        }
        Map<String, Object> stored = storedFields.get(docId);
        return new SearchResult(documentIds.get(docId), raw.score * quality,
            Collections.unmodifiableList(new ArrayList<>(match.keySet())),
            Collections.unmodifiableList(new ArrayList<>(raw.terms)),
            Collections.unmodifiableMap(match),
            stored == null ? Collections.emptyMap() : ordered(stored));
    }

    // -- index internals ---------------------------------------------------------------

    private static void forEachProcessed(Object processed, java.util.function.Consumer<String> action) {
        if (processed instanceof Collection || (processed != null && processed.getClass().isArray())) {
            for (Object t : Text.items(processed)) {
                action.accept(termString(t));
            }
        } else if (truthy(processed)) {
            action.accept(termString(processed));
        }
    }

    private static String termString(Object term) {
        if (!(term instanceof String)) {
            throw new MiniSearchException("key must be a string");
        }
        return (String) term;
    }

    private void addTerm(int fieldId, int documentId, String term) {
        Map<Integer, Map<Integer, Integer>> indexData = index.fetch(term, LinkedHashMap::new);
        Map<Integer, Integer> fieldIndex = indexData.get(fieldId);
        if (fieldIndex == null) {
            fieldIndex = new LinkedHashMap<>();
            fieldIndex.put(documentId, 1);
            indexData.put(fieldId, fieldIndex);
        } else {
            Integer docs = fieldIndex.get(documentId);
            fieldIndex.put(documentId, (docs == null ? 0 : docs) + 1);
        }
    }

    private void removeTerm(int fieldId, int documentId, String term) {
        if (!index.has(term)) {
            warnDocumentChanged(documentId, fieldId, term);
            return;
        }
        Map<Integer, Map<Integer, Integer>> indexData = index.fetch(term, LinkedHashMap::new);
        Map<Integer, Integer> fieldIndex = indexData.get(fieldId);
        if (fieldIndex == null || fieldIndex.get(documentId) == null) {
            warnDocumentChanged(documentId, fieldId, term);
        } else if (fieldIndex.get(documentId) <= 1) {
            if (fieldIndex.size() <= 1) {
                indexData.remove(fieldId);
            } else {
                fieldIndex.remove(documentId);
            }
        } else {
            fieldIndex.put(documentId, fieldIndex.get(documentId) - 1);
        }
        if (index.get(term).isEmpty()) {
            index.delete(term);
        }
    }

    private void warnDocumentChanged(int shortDocumentId, int fieldId, String term) {
        for (String fieldName : JsonText.order(fieldIds.keySet())) {
            Integer id = fieldIds.get(fieldName);
            if (id != null && id == fieldId) {
                Object docId = documentIds.get(shortDocumentId);
                options.logger.log("warn", "MiniSearch: document with ID "
                        + (docId == null && !documentIds.containsKey(shortDocumentId) ? "undefined" : Text.jsString(docId))
                        + " has changed before removal: term \"" + term + "\" was not present in field \"" + fieldName
                        + "\". Removing a document after it has changed can corrupt the index!",
                    "version_conflict");
                return;
            }
        }
    }

    private int addDocumentId(Object documentId) {
        int shortDocumentId = nextId;
        idToShortId.put(idKey(documentId), shortDocumentId);
        documentIds.put(shortDocumentId, documentId);
        documentCount += 1;
        nextId += 1;
        return shortDocumentId;
    }

    private void addFieldLength(int documentId, int fieldId, int count, int length) {
        List<Object> lengths = fieldLength.get(documentId);
        if (lengths == null) {
            lengths = new ArrayList<>();
            fieldLength.put(documentId, lengths);
        }
        while (lengths.size() <= fieldId) {
            lengths.add(HOLE);
        }
        lengths.set(fieldId, length);
        double average = avgOrZero(fieldId);
        double total = (average * count) + length;
        setAvg(fieldId, total / (count + 1));
    }

    private void removeFieldLength(int fieldId, int count, Object length) {
        if (count == 1) {
            setAvg(fieldId, 0.0);
            return;
        }
        double total = (avgAt(fieldId) * count) - lengthValue(length);
        setAvg(fieldId, total / (count - 1));
    }

    // this._avgFieldLength[fieldId] || 0
    private double avgOrZero(int fieldId) {
        double v = avgAt(fieldId);
        return Double.isNaN(v) ? 0 : v;
    }

    // this._avgFieldLength[fieldId] in arithmetic: null counts as 0, a missing entry as NaN
    private double avgAt(int fieldId) {
        if (fieldId < 0 || fieldId >= avgFieldLength.size()) {
            return Double.NaN;
        }
        Double v = avgFieldLength.get(fieldId);
        return v == null ? 0 : v;
    }

    private void setAvg(int fieldId, double value) {
        while (avgFieldLength.size() <= fieldId) {
            avgFieldLength.add(null);
        }
        avgFieldLength.set(fieldId, value);
    }

    private static double lengthAt(List<Object> lengths, int fieldId) {
        if (lengths == null || fieldId >= lengths.size()) {
            return Double.NaN;
        }
        return lengthValue(lengths.get(fieldId));
    }

    private static double lengthValue(Object length) {
        if (length == HOLE) {
            return Double.NaN;
        }
        return length == null ? 0 : ((Number) length).doubleValue();
    }

    private void saveStoredFields(int documentId, T doc) {
        if (options.storeFields.isEmpty()) {
            return;
        }
        Map<String, Object> documentFields = storedFields.get(documentId);
        if (documentFields == null) {
            documentFields = new LinkedHashMap<>();
            storedFields.put(documentId, documentFields);
        }
        for (String fieldName : options.storeFields) {
            Object value = options.extractField.extract(doc, fieldName);
            if (value != null) {
                documentFields.put(fieldName, value);
            } else if (options.defaultExtractField && doc instanceof Map && ((Map<?, ?>) doc).containsKey(fieldName)) {
                documentFields.put(fieldName, null); // JavaScript keeps null, but not undefined
            }
        }
    }

    private static int uniqueCount(List<String> tokens) {
        return new java.util.HashSet<>(tokens).size();
    }

    /** Document IDs compare as in a JavaScript Map: numbers by value (1 equals 1.0), anything else with equals. */
    private static Object idKey(Object id) {
        if (id instanceof Number && !(id instanceof java.math.BigInteger)) {
            double d = ((Number) id).doubleValue();
            return d == 0 ? 0.0 : d;
        }
        return id;
    }

    private static Map<String, Object> ordered(Map<String, Object> stored) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : JsonText.order(stored.keySet())) {
            out.put(k, stored.get(k));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> storedView(Map<String, Object> stored) {
        return stored == null ? null : ordered(stored);
    }

    // Array.prototype.sort with (a, b) => b.score - a.score: a stable sort that never throws.
    private static <X> List<X> sortByScore(List<X> list, ToDoubleFunction<X> score) {
        int n = list.size();
        if (n < 2) {
            return list;
        }
        @SuppressWarnings("unchecked")
        X[] a = (X[]) list.toArray();
        @SuppressWarnings("unchecked")
        X[] tmp = (X[]) new Object[n];
        mergeSort(a, tmp, 0, n, score);
        return new ArrayList<>(Arrays.asList(a));
    }

    private static <X> void mergeSort(X[] a, X[] tmp, int from, int to, ToDoubleFunction<X> score) {
        if (to - from < 2) {
            return;
        }
        int mid = (from + to) >>> 1;
        mergeSort(a, tmp, from, mid, score);
        mergeSort(a, tmp, mid, to, score);
        int i = from;
        int j = mid;
        int k = from;
        while (i < mid && j < to) {
            double diff = score.applyAsDouble(a[i]) - score.applyAsDouble(a[j]);
            // take from the right only when it is strictly better (b - a < 0 means a first)
            if (diff < 0) {
                tmp[k++] = a[j++];
            } else {
                tmp[k++] = a[i++];
            }
        }
        while (i < mid) {
            tmp[k++] = a[i++];
        }
        while (j < to) {
            tmp[k++] = a[j++];
        }
        System.arraycopy(tmp, from, a, from, to - from);
    }

    // -- saving and loading ----------------------------------------------------------------

    /**
     * The index as JSON: what {@code JSON.stringify(miniSearch)} writes in
     * JavaScript, byte for byte, and what {@code MiniSearch.loadJSON} reads.
     * Stored fields and IDs must be JSON values (strings, numbers, booleans,
     * null, maps and lists).
     *
     * @return the index as JSON text
     */
    public String toJSON() {
        return JsonText.stringify(asPlainObject());
    }

    /**
     * The index as plain data, as MiniSearch's toJSON() returns it.
     *
     * @return maps, lists, numbers and strings
     */
    public Map<String, Object> asPlainObject() {
        List<Object> indexOut = new ArrayList<>();
        for (Map.Entry<String, Map<Integer, Map<Integer, Integer>>> e : index) {
            Map<String, Object> data = new LinkedHashMap<>();
            for (Map.Entry<Integer, Map<Integer, Integer>> fe : e.getValue().entrySet()) {
                Map<String, Object> freqs = new LinkedHashMap<>();
                for (Map.Entry<Integer, Integer> d : fe.getValue().entrySet()) {
                    freqs.put(Integer.toString(d.getKey()), d.getValue());
                }
                data.put(Integer.toString(fe.getKey()), freqs);
            }
            indexOut.add(Arrays.asList(e.getKey(), data));
        }
        Map<String, Object> ids = new LinkedHashMap<>();
        documentIds.forEach((k, v) -> ids.put(Integer.toString(k), v));
        Map<String, Object> lengths = new LinkedHashMap<>();
        fieldLength.forEach((k, v) -> {
            List<Object> list = new ArrayList<>(v.size());
            for (Object x : v) {
                list.add(x == HOLE ? null : x);
            }
            lengths.put(Integer.toString(k), list);
        });
        Map<String, Object> stored = new LinkedHashMap<>();
        storedFields.forEach((k, v) -> stored.put(Integer.toString(k), new LinkedHashMap<>(v)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("documentCount", documentCount);
        out.put("nextId", nextId);
        out.put("documentIds", ids);
        out.put("fieldIds", new LinkedHashMap<>(fieldIds));
        out.put("fieldLength", lengths);
        out.put("averageFieldLength", new ArrayList<>(avgFieldLength));
        out.put("storedFields", stored);
        out.put("dirtCount", dirtCount);
        out.put("index", indexOut);
        out.put("serializationVersion", SERIALIZATION_VERSION);
        return out;
    }

    /**
     * Loads an index saved with {@link #toJSON()} or with
     * {@code JSON.stringify(miniSearch)} in JavaScript.
     *
     * @param <T> the document type
     * @param json the saved index
     * @param options the options the index was built with
     * @return the index
     */
    public static <T> MiniSearch<T> loadJSON(String json, Options<T> options) {
        if (options == null) {
            throw new MiniSearchException("MiniSearch: loadJSON should be given the same options used when serializing the index");
        }
        Object data = JsonText.parse(json);
        if (!(data instanceof Map)) {
            throw new MiniSearchException("MiniSearch: cannot deserialize an index created with an incompatible version");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> js = (Map<String, Object>) data;
        return loadJS(js, options);
    }

    /**
     * Loads an index from plain data, as MiniSearch.loadJS does.
     *
     * @param <T> the document type
     * @param js the index as {@link #asPlainObject()} returns it, or as parsed JSON
     * @param options the options the index was built with
     * @return the index
     */
    @SuppressWarnings("unchecked")
    public static <T> MiniSearch<T> loadJS(Map<String, Object> js, Options<T> options) {
        if (options == null) {
            throw new MiniSearchException("MiniSearch: loadJSON should be given the same options used when serializing the index");
        }
        Object version = js.get("serializationVersion");
        int v = version instanceof Number && ((Number) version).doubleValue() == 1 ? 1
            : version instanceof Number && ((Number) version).doubleValue() == 2 ? 2 : 0;
        if (v == 0) {
            throw new MiniSearchException("MiniSearch: cannot deserialize an index created with an incompatible version");
        }
        MiniSearch<T> ms = new MiniSearch<>(options);
        ms.documentCount = intOf(js.get("documentCount"));
        ms.nextId = intOf(js.get("nextId"));
        ms.idToShortId = new HashMap<>();
        Map<String, Object> fieldIds = (Map<String, Object>) js.get("fieldIds");
        ms.fieldIds = new LinkedHashMap<>();
        for (String k : JsonText.order(fieldIds.keySet())) {
            ms.fieldIds.put(k, intOf(fieldIds.get(k)));
        }
        ms.avgFieldLength = new ArrayList<>();
        for (Object x : (List<Object>) js.get("averageFieldLength")) {
            ms.avgFieldLength.add(x == null ? null : ((Number) x).doubleValue());
        }
        Object dirt = js.get("dirtCount");
        ms.dirtCount = dirt instanceof Number ? intOf(dirt) : 0;
        ms.index = new RadixTree<>();

        ms.documentIds = new LinkedHashMap<>();
        Map<String, Object> ids = (Map<String, Object>) js.get("documentIds");
        for (String k : JsonText.order(ids.keySet())) {
            ms.documentIds.put(parseIntKey(k), ids.get(k));
        }
        ms.fieldLength = new LinkedHashMap<>();
        Map<String, Object> lengths = (Map<String, Object>) js.get("fieldLength");
        for (String k : JsonText.order(lengths.keySet())) {
            ms.fieldLength.put(parseIntKey(k), new ArrayList<>((List<Object>) lengths.get(k)));
        }
        ms.storedFields = new LinkedHashMap<>();
        Map<String, Object> stored = (Map<String, Object>) js.get("storedFields");
        for (String k : JsonText.order(stored.keySet())) {
            Object fields = stored.get(k);
            ms.storedFields.put(parseIntKey(k), fields instanceof Map ? new LinkedHashMap<>((Map<String, Object>) fields) : null);
        }
        for (Map.Entry<Integer, Object> e : ms.documentIds.entrySet()) {
            ms.idToShortId.put(idKey(e.getValue()), e.getKey());
        }
        for (Object item : (List<Object>) js.get("index")) {
            List<Object> pair = (List<Object>) item;
            String term = (String) pair.get(0);
            Map<String, Object> termData = (Map<String, Object>) pair.get(1);
            Map<Integer, Map<Integer, Integer>> dataMap = new LinkedHashMap<>();
            for (String fieldId : JsonText.order(termData.keySet())) {
                Map<String, Object> entry = (Map<String, Object>) termData.get(fieldId);
                if (v == 1) {
                    entry = (Map<String, Object>) entry.get("ds");
                }
                Map<Integer, Integer> freqs = new LinkedHashMap<>();
                for (String shortId : JsonText.order(entry.keySet())) {
                    freqs.put(parseIntKey(shortId), intOf(entry.get(shortId)));
                }
                dataMap.put(parseIntKey(fieldId), freqs);
            }
            ms.index.set(term, dataMap);
        }
        return ms;
    }

    private static int intOf(Object n) {
        return ((Number) n).intValue();
    }

    // parseInt(key, 10)
    private static int parseIntKey(String key) {
        String s = key.trim();
        int i = 0;
        if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) {
            i++;
        }
        int start = i;
        while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
            i++;
        }
        if (i == start) {
            throw new MiniSearchException("MiniSearch: invalid numeric key \"" + key + "\" in the saved index");
        }
        return (int) Long.parseLong(s.substring(0, i));
    }

    @Override
    public String toString() {
        return "MiniSearch{documentCount=" + documentCount + ", termCount=" + termCount() + "}";
    }
}
