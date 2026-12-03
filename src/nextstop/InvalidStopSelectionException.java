package nextstop;

/** Thrown when a student picks the same pickup/dropoff stop or an unknown stop id. */
public class InvalidStopSelectionException extends Exception {
    public InvalidStopSelectionException(String message) {
        super(message);
    }
}
