package io.github.abdulmoueed6alvi.minisearch;

import java.util.List;

/** A query suggested by {@link MiniSearch#autoSuggest}. */
public final class Suggestion {
    private final String suggestion;
    private final List<String> terms;
    private final double score;

    Suggestion(String suggestion, List<String> terms, double score) {
        this.suggestion = suggestion;
        this.terms = terms;
        this.score = score;
    }

    /** @return the suggested query: the matched terms joined with spaces */
    public String suggestion() {
        return suggestion;
    }

    /** @return the matched terms */
    public List<String> terms() {
        return terms;
    }

    /** @return the average score of the documents it matches */
    public double score() {
        return score;
    }

    @Override
    public String toString() {
        return "Suggestion{suggestion=" + JsonText.quoteJson(suggestion) + ", terms=" + terms + ", score=" + Num.format(score) + "}";
    }
}
