package smarttransit;

/** Custom exception: no shuttle service right now (weekend, Friday prayer break or outside service hours). */
public class ServiceUnavailableException extends Exception {
    public ServiceUnavailableException(String message) {
        super(message);
    }
}
