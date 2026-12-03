package nextstop;

/** Thrown when a stop id, bus id, or request id cannot be found in the arrays. */
public class NextStopException extends Exception {
    public NextStopException(String message) {
        super(message);
    }
}
