package smarttransit;

/** Custom exception: Wrong user ID or password. */
public class AuthenticationException extends Exception {
    public AuthenticationException(String message) {
        super(message);
    }
}
