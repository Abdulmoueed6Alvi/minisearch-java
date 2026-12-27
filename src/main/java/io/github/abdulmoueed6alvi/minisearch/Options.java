package io.github.abdulmoueed6alvi.minisearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * How a {@link MiniSearch} index is built, with MiniSearch's option names.
 * Pass the same options to {@link MiniSearch#loadJSON} that the index was
 * built with.
 *
 * <pre>{@code
 * Options<Map<String, Object>> options = Options.<Map<String, Object>>builder()
 *     .fields("title", "text")
 *     .storeFields("title")
 *     .build();
 * }</pre>
 *
 * @param <T> the document type
 */
public final class Options<T> {
    final List<String> fields;
    final String idField;
    final List<String> storeFields;
    final Functions.ExtractField<T> extractField;
    final Functions.StringifyField stringifyField;
    final Functions.Tokenize tokenize;
    final Functions.ProcessTerm processTerm;
    final Functions.Logger logger;
    final AutoVacuum autoVacuum;
    final SearchOptions searchOptions;
    final SearchOptions autoSuggestOptions;
    final boolean defaultExtractField;

    private Options(Builder<T> b) {
        if (b.fields == null) {
            throw new MiniSearchException("MiniSearch: option \"fields\" must be provided");
        }
        fields = b.fields;
        idField = b.idField;
        storeFields = b.storeFields;
        defaultExtractField = b.extractField == null;
        extractField = b.extractField != null ? b.extractField : Defaults::extractField;
        stringifyField = b.stringifyField != null ? b.stringifyField : Defaults::stringifyField;
        tokenize = b.tokenize != null ? b.tokenize : Defaults::tokenize;
        processTerm = b.processTerm != null ? b.processTerm : Defaults::processTerm;
        logger = b.logger != null ? b.logger : Defaults::log;
        autoVacuum = b.autoVacuum;
        searchOptions = b.searchOptions;
        autoSuggestOptions = b.autoSuggestOptions;
    }

    /**
     * @param <T> the document type
     * @return a builder
     */
    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    /**
     * @param <T> the document type
     * @param documentType the document class, to fix the type
     * @return a builder
     */
    public static <T> Builder<T> builder(Class<T> documentType) {
        return new Builder<>();
    }

    /** @return the indexed fields */
    public List<String> fields() {
        return fields;
    }

    /** @return the ID field */
    public String idField() {
        return idField;
    }

    /** @return the stored fields */
    public List<String> storeFields() {
        return storeFields;
    }

    /**
     * Builds {@link Options}.
     *
     * @param <T> the document type
     */
    public static final class Builder<T> {
        private List<String> fields;
        private String idField = "id";
        private List<String> storeFields = Collections.emptyList();
        private Functions.ExtractField<T> extractField;
        private Functions.StringifyField stringifyField;
        private Functions.Tokenize tokenize;
        private Functions.ProcessTerm processTerm;
        private Functions.Logger logger;
        private AutoVacuum autoVacuum = AutoVacuum.DEFAULT;
        private SearchOptions searchOptions = SearchOptions.create();
        private SearchOptions autoSuggestOptions = SearchOptions.create();

        private Builder() {
        }

        /**
         * @param fields the document fields to index (required)
         * @return this builder
         */
        public Builder<T> fields(String... fields) {
            this.fields = Collections.unmodifiableList(Arrays.asList(fields.clone()));
            return this;
        }

        /**
         * @param fields the document fields to index (required)
         * @return this builder
         */
        public Builder<T> fields(List<String> fields) {
            return fields(fields.toArray(new String[0]));
        }

        /**
         * @param idField the field with each document's unique ID (default "id")
         * @return this builder
         */
        public Builder<T> idField(String idField) {
            this.idField = idField;
            return this;
        }

        /**
         * @param storeFields fields kept in the index and returned with each result
         * @return this builder
         */
        public Builder<T> storeFields(String... storeFields) {
            this.storeFields = Collections.unmodifiableList(Arrays.asList(storeFields.clone()));
            return this;
        }

        /**
         * @param storeFields fields kept in the index and returned with each result
         * @return this builder
         */
        public Builder<T> storeFields(List<String> storeFields) {
            return storeFields(storeFields.toArray(new String[0]));
        }

        /**
         * @param extractField reads a field of a document. The default reads a
         *     Map's key, a record's component, a public field or a getter.
         * @return this builder
         */
        public Builder<T> extractField(Functions.ExtractField<T> extractField) {
            this.extractField = extractField;
            return this;
        }

        /**
         * @param stringifyField turns a field value into text. The default
         *     writes it as JavaScript's toString() does.
         * @return this builder
         */
        public Builder<T> stringifyField(Functions.StringifyField stringifyField) {
            this.stringifyField = stringifyField;
            return this;
        }

        /**
         * @param tokenize splits text into terms. The default splits on spaces
         *     and punctuation, as MiniSearch does.
         * @return this builder
         */
        public Builder<T> tokenize(Functions.Tokenize tokenize) {
            this.tokenize = tokenize;
            return this;
        }

        /**
         * @param processTerm normalizes terms. The default lowercases them.
         * @return this builder
         */
        public Builder<T> processTerm(Functions.ProcessTerm processTerm) {
            this.processTerm = processTerm;
            return this;
        }

        /**
         * @param logger receives warnings. The default prints them to System.err.
         * @return this builder
         */
        public Builder<T> logger(Functions.Logger logger) {
            this.logger = logger;
            return this;
        }

        /**
         * @param autoVacuum whether discarding documents cleans up the index
         *     when enough are discarded (default true)
         * @return this builder
         */
        public Builder<T> autoVacuum(boolean autoVacuum) {
            this.autoVacuum = autoVacuum ? AutoVacuum.DEFAULT : null;
            return this;
        }

        /**
         * @param autoVacuum when discarding documents cleans up the index
         * @return this builder
         */
        public Builder<T> autoVacuum(AutoVacuum autoVacuum) {
            this.autoVacuum = autoVacuum;
            return this;
        }

        /**
         * @param searchOptions default options for every search
         * @return this builder
         */
        public Builder<T> searchOptions(SearchOptions searchOptions) {
            this.searchOptions = searchOptions;
            return this;
        }

        /**
         * @param autoSuggestOptions default options for autoSuggest
         * @return this builder
         */
        public Builder<T> autoSuggestOptions(SearchOptions autoSuggestOptions) {
            this.autoSuggestOptions = autoSuggestOptions;
            return this;
        }

        /** @return the options */
        public Options<T> build() {
            return new Options<>(this);
        }
    }

    /**
     * When discarded documents trigger a vacuum: once at least minDirtCount
     * documents are discarded and they are at least minDirtFactor of the index.
     */
    public static final class AutoVacuum {
        /** MiniSearch's default: 20 documents and 10% of the index. */
        public static final AutoVacuum DEFAULT = new AutoVacuum(20, 0.1);

        final int minDirtCount;
        final double minDirtFactor;

        /**
         * @param minDirtCount discarded documents needed (0 means the default, 20)
         * @param minDirtFactor share of the index needed (0 means the default, 0.1)
         */
        public AutoVacuum(int minDirtCount, double minDirtFactor) {
            this.minDirtCount = minDirtCount;
            this.minDirtFactor = minDirtFactor;
        }
    }
}
