package smarttransit;

/**
 * Member 3 - Custom exception thrown when the AI service cannot be reached
 * (missing API key, no internet, or a bad HTTP response).
 *
 * Carries a reasonCode so the website can show WHY the AI call failed:
 * NO_KEY, NO_INTERNET, BAD_RESPONSE, EMPTY_PROMPT, UNKNOWN.
 * Fully backwards compatible: existing code that only uses getMessage() is unaffected.
 */
public class AIServiceException extends Exception {

    private String reasonCode;

    public AIServiceException(String message) {
        super(message);
        this.reasonCode = "UNKNOWN";
    }

    public AIServiceException(String message, String reasonCode) {
        super(message);
        this.reasonCode = reasonCode;
    }

    public String getReasonCode() {
        return reasonCode;
    }
}
