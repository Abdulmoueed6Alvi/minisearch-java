package io.github.abdulmoueed6alvi.minisearch;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One search result: the document's ID, its score, the terms that matched and
 * the document's stored fields.
 */
public final class SearchResult {
    private final Object id;
    private final double score;
    private final List<String> terms;
    private final List<String> queryTerms;
    private final Map<String, List<String>> match;
    private final Map<String, Object> storedFields;

    SearchResult(Object id, double score, List<String> terms, List<String> queryTerms,
                 Map<String, List<String>> match, Map<String, Object> storedFields) {
        this.id = id;
        this.score = score;
        this.terms = terms;
        this.queryTerms = queryTerms;
        this.match = match;
        this.storedFields = storedFields;
    }

    /** @return the document ID */
    public Object id() {
        return id;
    }

    /** @return the score; higher is better */
    public double score() {
        return score;
    }

    /** @return the document terms that matched (with prefix and fuzzy matches, these differ from the query terms) */
    public List<String> terms() {
        return terms;
    }

    /** @return the query terms that matched */
    public List<String> queryTerms() {
        return queryTerms;
    }

    /** @return each matched document term with the fields it was found in */
    public Map<String, List<String>> match() {
        return match;
    }

    /** @return the document's stored fields (empty when none are stored) */
    public Map<String, Object> storedFields() {
        return storedFields;
    }

    /**
     * @param field a stored field's name
     * @return its value, or null
     */
    public Object get(String field) {
        return storedFields.get(field);
    }

    /**
     * The result as MiniSearch returns it in JavaScript: id, score, terms,
     * queryTerms and match, with the stored fields copied in (a stored field
     * with one of these names replaces it, as Object.assign does).
     *
     * @return a new map in JavaScript's key order
     */
    public Map<String, Object> toMap() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("id", id);
        raw.put("score", score);
        raw.put("terms", terms);
        raw.put("queryTerms", queryTerms);
        raw.put("match", match);
        raw.putAll(storedFields);
        Map<String, Object> ordered = new LinkedHashMap<>();
        for (String k : JsonText.order(raw.keySet())) {
            ordered.put(k, raw.get(k));
        }
        return Collections.unmodifiableMap(ordered);
    }

    @Override
    public String toString() {
        return "SearchResult" + toMap();
    }
}
