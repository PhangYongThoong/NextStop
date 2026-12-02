package smarttransit;

/** Custom exception: the chosen pickup / drop-off stops are missing, identical or not connected. */
public class InvalidStopSelectionException extends Exception {
    public InvalidStopSelectionException(String message) {
        super(message);
    }
}
