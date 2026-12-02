package smarttransit;

/** Custom exception: No active bus has a free seat. */
public class BusFullException extends Exception {
    public BusFullException(String message) {
        super(message);
    }
}
