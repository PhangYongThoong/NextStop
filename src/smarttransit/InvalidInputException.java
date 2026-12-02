package smarttransit;

/** Custom exception: Bad input: empty fields, non-numbers, duplicates, over-capacity counts. */
public class InvalidInputException extends Exception {
    public InvalidInputException(String message) {
        super(message);
    }
}
