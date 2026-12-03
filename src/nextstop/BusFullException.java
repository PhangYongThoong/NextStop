package nextstop;

/** Thrown when a bus has no seats left for a new passenger. */
public class BusFullException extends Exception {
    public BusFullException(String message) {
        super(message);
    }
}
