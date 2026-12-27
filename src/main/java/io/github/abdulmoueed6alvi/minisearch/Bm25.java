package io.github.abdulmoueed6alvi.minisearch;

/**
 * Parameters of the BM25+ ranking.
 */
public final class Bm25 {
    /** MiniSearch's defaults: k 1.2, b 0.7, d 0.5. */
    public static final Bm25 DEFAULT = new Bm25(1.2, 0.7, 0.5);

    private final double k;
    private final double b;
    private final double d;

    /**
     * @param k term frequency saturation
     * @param b length normalization
     * @param d the BM25+ frequency normalization lower bound
     */
    public Bm25(double k, double b, double d) {
        this.k = k;
        this.b = b;
        this.d = d;
    }

    /** @return k */
    public double k() {
        return k;
    }

    /** @return b */
    public double b() {
        return b;
    }

    /** @return d */
    public double d() {
        return d;
    }

    @Override
    public String toString() {
        return "Bm25{k=" + Num.format(k) + ", b=" + Num.format(b) + ", d=" + Num.format(d) + "}";
    }
}
