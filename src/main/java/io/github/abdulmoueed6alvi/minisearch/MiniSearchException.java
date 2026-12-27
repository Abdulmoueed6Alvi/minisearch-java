package io.github.abdulmoueed6alvi.minisearch;

/** An error MiniSearch reports, with the same message the JavaScript library uses. */
public class MiniSearchException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** @param message what went wrong */
    public MiniSearchException(String message) {
        super(message);
    }
}
