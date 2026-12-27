package io.github.abdulmoueed6alvi.minisearch;

import java.util.List;
import java.util.Map;

/** The function types that MiniSearch's options take. */
public final class Functions {
    private Functions() {
    }

    /**
     * Reads a field of a document: {@code (document, fieldName) -> value}. Return
     * null when the document has no such field.
     *
     * @param <T> the document type
     */
    @FunctionalInterface
    public interface ExtractField<T> {
        /**
         * @param document the document
         * @param fieldName the field to read, or the ID field
         * @return the value, or null
         */
        Object extract(T document, String fieldName);
    }

    /** Turns a field value into the text to index: {@code (value, fieldName) -> text}. */
    @FunctionalInterface
    public interface StringifyField {
        /**
         * @param value the field's value (not null)
         * @param fieldName the field
         * @return the text to tokenize
         */
        String stringify(Object value, String fieldName);
    }

    /** Splits text into terms: {@code (text, fieldName) -> terms}. */
    @FunctionalInterface
    public interface Tokenize {
        /**
         * @param text the text
         * @param fieldName the field being indexed, or null for a search query
         * @return the terms
         */
        List<String> tokenize(String text, String fieldName);
    }

    /**
     * Normalizes a term: {@code (term, fieldName) -> result}. The result can be a
     * String, a Collection or array of strings (each indexed), or null,
     * {@code Boolean.FALSE} or "" to drop the term.
     */
    @FunctionalInterface
    public interface ProcessTerm {
        /**
         * @param term a term from the tokenizer
         * @param fieldName the field being indexed, or null for a search query
         * @return the processed term or terms
         */
        Object process(String term, String fieldName);
    }

    /** Receives MiniSearch's warnings: {@code (level, message, code)}. */
    @FunctionalInterface
    public interface Logger {
        /**
         * @param level "debug", "info", "warn" or "error"
         * @param message the message
         * @param code a code such as "version_conflict", or null
         */
        void log(String level, String message, String code);
    }

    /** Decides something for each query term: {@code (term, index, allTerms) -> boolean}. */
    @FunctionalInterface
    public interface TermPredicate {
        /**
         * @param term the query term
         * @param index its position in the query
         * @param terms all query terms
         * @return the decision
         */
        boolean test(String term, int index, List<String> terms);
    }

    /** A number for each query term: {@code (term, index, allTerms) -> number}. */
    @FunctionalInterface
    public interface TermNumber {
        /**
         * @param term the query term
         * @param index its position in the query
         * @param terms all query terms
         * @return the number
         */
        double apply(String term, int index, List<String> terms);
    }

    /** A boost for each matching document: {@code (id, term, storedFields) -> boost}. */
    @FunctionalInterface
    public interface BoostDocument {
        /**
         * @param id the document ID
         * @param term the matched term ("" for a wildcard query)
         * @param storedFields the document's stored fields, or null
         * @return the boost; 0 leaves the document out
         */
        double boost(Object id, String term, Map<String, Object> storedFields);
    }
}
