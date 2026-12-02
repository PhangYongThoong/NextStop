package smarttransit;

/** Custom exception: AI key missing, network failure, HTTP error or unreadable reply. */
public class AIServiceException extends Exception {
    public AIServiceException(String message) {
        super(message);
    }
}
