package io.github.abdulmoueed6alvi.minisearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Options for {@link MiniSearch#search} and {@link MiniSearch#autoSuggest}, with
 * MiniSearch's names. Immutable: each method returns a copy with one more
 * option set. Options not set here come from the defaults given to the index.
 *
 * <pre>{@code
 * SearchOptions.create().prefix(true).fuzzy(0.2).boost("title", 2)
 * }</pre>
 */
public final class SearchOptions {
    private static final SearchOptions EMPTY = new SearchOptions(Collections.emptyMap());

    // Set options, as the keys of a JavaScript object: merging works like {...a, ...b}.
    final Map<String, Object> props;

    private SearchOptions(Map<String, Object> props) {
        this.props = props;
    }

    /** @return options with nothing set */
    public static SearchOptions create() {
        return EMPTY;
    }

    SearchOptions with(String name, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(props);
        copy.remove(name);
        copy.put(name, value);
        return new SearchOptions(Collections.unmodifiableMap(copy));
    }

    /** {...this, ...other} */
    SearchOptions merge(SearchOptions other) {
        if (other == null || other.props.isEmpty()) {
            return this;
        }
        if (props.isEmpty()) {
            return other;
        }
        Map<String, Object> copy = new LinkedHashMap<>(props);
        for (Map.Entry<String, Object> e : other.props.entrySet()) {
            copy.put(e.getKey(), e.getValue());
        }
        return new SearchOptions(Collections.unmodifiableMap(copy));
    }

    boolean has(String name) {
        return props.containsKey(name);
    }

    Object get(String name) {
        return props.get(name);
    }

    /**
     * @param fields the fields to search, instead of all indexed fields
     * @return a copy with this option set
     */
    public SearchOptions fields(String... fields) {
        return with("fields", Collections.unmodifiableList(Arrays.asList(fields.clone())));
    }

    /**
     * @param fields the fields to search, instead of all indexed fields
     * @return a copy with this option set
     */
    public SearchOptions fields(List<String> fields) {
        return fields(fields.toArray(new String[0]));
    }

    /**
     * @param filter keeps only the results it accepts
     * @return a copy with this option set
     */
    public SearchOptions filter(Predicate<SearchResult> filter) {
        return with("filter", filter);
    }

    /**
     * @param field a field name
     * @param boost how much more a match in that field counts (default 1)
     * @return a copy with this field's boost added to the boosts set so far
     */
    @SuppressWarnings("unchecked")
    public SearchOptions boost(String field, double boost) {
        Map<String, Double> boosts = new LinkedHashMap<>();
        Object current = props.get("boost");
        if (current != null) {
            boosts.putAll((Map<String, Double>) current);
        }
        boosts.remove(field);
        boosts.put(field, boost);
        return with("boost", Collections.unmodifiableMap(boosts));
    }

    /**
     * @param boosts field name to boost, replacing any boosts set so far
     * @return a copy with this option set
     */
    public SearchOptions boost(Map<String, ? extends Number> boosts) {
        Map<String, Double> copy = new LinkedHashMap<>();
        boosts.forEach((k, v) -> copy.put(k, v == null ? null : v.doubleValue()));
        return with("boost", Collections.unmodifiableMap(copy));
    }

    /**
     * @param boostTerm a boost for each query term
     * @return a copy with this option set
     */
    public SearchOptions boostTerm(Functions.TermNumber boostTerm) {
        return with("boostTerm", boostTerm);
    }

    /**
     * @param fuzzy weight of fuzzy matches (default 0.45)
     * @param prefix weight of prefix matches (default 0.375)
     * @return a copy with this option set
     */
    public SearchOptions weights(double fuzzy, double prefix) {
        return with("weights", new Double[] {fuzzy, prefix});
    }

    /**
     * @param fuzzy weight of fuzzy matches; the prefix weight stays at its default
     * @return a copy with this option set
     */
    public SearchOptions fuzzyWeight(double fuzzy) {
        return with("weights", new Double[] {fuzzy, null});
    }

    /**
     * @param prefix weight of prefix matches; the fuzzy weight stays at its default
     * @return a copy with this option set
     */
    public SearchOptions prefixWeight(double prefix) {
        return with("weights", new Double[] {null, prefix});
    }

    /**
     * @param boostDocument a boost for each matching document
     * @return a copy with this option set
     */
    public SearchOptions boostDocument(Functions.BoostDocument boostDocument) {
        return with("boostDocument", boostDocument);
    }

    /**
     * @param prefix whether terms also match longer terms that start with them
     * @return a copy with this option set
     */
    public SearchOptions prefix(boolean prefix) {
        return with("prefix", prefix);
    }

    /**
     * @param prefix decides for each query term whether it is a prefix
     * @return a copy with this option set
     */
    public SearchOptions prefix(Functions.TermPredicate prefix) {
        return with("prefix", prefix);
    }

    /**
     * @param fuzzy true for fuzzy matching with 0.2 (MiniSearch's default), false for none
     * @return a copy with this option set
     */
    public SearchOptions fuzzy(boolean fuzzy) {
        return with("fuzzy", fuzzy);
    }

    /**
     * @param fuzzy below 1, the edit distance allowed as a share of the term's
     *     length (0.2 allows one edit in five characters); 1 or more, the edit
     *     distance itself; 0 for none
     * @return a copy with this option set
     */
    public SearchOptions fuzzy(double fuzzy) {
        return with("fuzzy", fuzzy);
    }

    /**
     * @param fuzzy the fuzzy setting for each query term, as for {@link #fuzzy(double)}
     * @return a copy with this option set
     */
    public SearchOptions fuzzy(Functions.TermNumber fuzzy) {
        return with("fuzzy", fuzzy);
    }

    /**
     * @param maxFuzzy the largest edit distance a fractional fuzzy setting allows (default 6)
     * @return a copy with this option set
     */
    public SearchOptions maxFuzzy(int maxFuzzy) {
        return with("maxFuzzy", maxFuzzy);
    }

    /**
     * @param combineWith "or" (default), "and" or "and_not", in any case
     * @return a copy with this option set
     */
    public SearchOptions combineWith(String combineWith) {
        return with("combineWith", combineWith);
    }

    /**
     * @param combineWith how the results of the query terms combine
     * @return a copy with this option set
     */
    public SearchOptions combineWith(CombineWith combineWith) {
        return with("combineWith", combineWith.name().toLowerCase(Locale.ROOT));
    }

    /**
     * @param tokenize splits the query into terms (the field name is null)
     * @return a copy with this option set
     */
    public SearchOptions tokenize(Functions.Tokenize tokenize) {
        return with("tokenize", tokenize);
    }

    /**
     * @param processTerm normalizes query terms (the field name is null)
     * @return a copy with this option set
     */
    public SearchOptions processTerm(Functions.ProcessTerm processTerm) {
        return with("processTerm", processTerm);
    }

    /**
     * @param bm25 the ranking parameters
     * @return a copy with this option set
     */
    public SearchOptions bm25(Bm25 bm25) {
        return with("bm25", bm25);
    }

    @Override
    public String toString() {
        return "SearchOptions" + props.keySet();
    }

    /** How the results of several query terms or queries combine. */
    public enum CombineWith {
        /** Documents that match any term (the default for search). */
        OR,
        /** Documents that match every term (the default for autoSuggest). */
        AND,
        /** Documents that match the first term but none of the others. */
        AND_NOT
    }
}
