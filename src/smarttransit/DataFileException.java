package smarttransit;

/**
 * Custom exception: a line in one of the data .txt files is broken (wrong number
 * of fields, a bad number, an unknown status...). FileManager catches it, skips
 * that line with a warning and keeps loading, so one bad line never crashes the program.
 */
public class DataFileException extends Exception {
    public DataFileException(String file, int lineNo, String problem) {
        super(file + " line " + lineNo + ": " + problem);
    }
}
