package smarttransit;

/** Custom exception: Passenger already has an active booking. */
public class DuplicateBookingException extends Exception {
    public DuplicateBookingException(String message) {
        super(message);
    }
}
