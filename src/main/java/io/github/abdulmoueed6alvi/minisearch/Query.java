package io.github.abdulmoueed6alvi.minisearch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A search query: a string, the {@link #wildcard()} that matches every
 * document, or a combination of queries with their own options.
 *
 * <pre>{@code
 * Query.combine(SearchOptions.create().combineWith("and"),
 *     "php", Query.combine(SearchOptions.create().combineWith("or").prefix(true), "rust", "javascript"))
 * }</pre>
 */
public abstract class Query {
    private static final Query WILDCARD = new Query() {
        @Override
        public String toString() {
            return "Query.wildcard()";
        }
    };

    Query() {
    }

    /**
     * @param text the query text
     * @return a query for this text
     */
    public static Query of(String text) {
        return new Text(text);
    }

    /** @return the query that matches every document (MiniSearch.wildcard) */
    public static Query wildcard() {
        return WILDCARD;
    }

    /**
     * @param options options for these queries (combineWith, prefix, filter and so on)
     * @param queries strings or {@link Query} objects
     * @return the combined query
     */
    public static Query combine(SearchOptions options, Object... queries) {
        List<Query> list = new ArrayList<>();
        for (Object q : queries) {
            list.add(from(q));
        }
        return new Combination(options == null ? SearchOptions.create() : options, list);
    }

    /**
     * @param options options for these queries
     * @param queries the queries
     * @return the combined query
     */
    public static Query combine(SearchOptions options, List<?> queries) {
        return combine(options, queries.toArray());
    }

    static Query from(Object q) {
        if (q instanceof Query) {
            return (Query) q;
        }
        if (q instanceof String) {
            return new Text((String) q);
        }
        throw new IllegalArgumentException("A query is a String or a Query, not " + q);
    }

    boolean isWildcard() {
        return this == WILDCARD;
    }

    static final class Text extends Query {
        final String text;

        Text(String text) {
            if (text == null) {
                throw new NullPointerException("query text");
            }
            this.text = text;
        }

        @Override
        public String toString() {
            return "Query.of(" + JsonText.quoteJson(text) + ")";
        }
    }

    static final class Combination extends Query {
        final SearchOptions options;
        final List<Query> queries;

        Combination(SearchOptions options, List<Query> queries) {
            this.options = options;
            this.queries = Collections.unmodifiableList(queries);
        }

        @Override
        public String toString() {
            return "Query.combine(" + options + ", " + queries + ")";
        }
    }
}
