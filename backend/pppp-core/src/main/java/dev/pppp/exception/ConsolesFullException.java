package dev.pppp.exception;

/** Every console pppp.consoles.max allows is running: the player waits for one to free up (409). */
public class ConsolesFullException extends IllegalStateException {
    public ConsolesFullException(int max) {
        this("All " + max + " Game Boys are in use; one frees up when someone stops playing");
    }

    /** As a worker reported it. */
    public ConsolesFullException(String message) {
        super(message);
    }
}
