package nextstop;

/** Thrown when a .txt data file is missing, unreadable, or has a malformed line. */
public class DataFileException extends Exception {
    public DataFileException(String message) {
        super(message);
    }
}
