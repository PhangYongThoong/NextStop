package nextstop;

/**
 * Member 2 - NextStopFileHelper.java
 *
 * A tiny file-reading/writing helper that wraps java.io.IOException in
 * NextStop's custom DataFileException, so FileManager, NextStopApp and
 * the GUI can recover gracefully instead of crashing.
 *
 * Plain character streams only (BufferedReader / PrintWriter) - no Java
 * Collections; lines are returned in a fixed-size String array plus an
 * int counter, matching the project's plain-array rule.
 */
import java.io.IOException;

public class NextStopFileHelper {

    /**
     * Reads all lines of a .txt data file (stops.txt, buses.txt, requests.txt...)
     * into a plain String array. Returns the number of lines read through 'count'
     * (a one-element int array used as an output parameter).
     * maxLines caps the array size (set it generously, e.g. 100).
     *
     * Throws DataFileException when the file cannot be opened or read.
     */
    public String[] readLines(String fileName, int maxLines, int[] count) throws DataFileException {
        count[0] = 0;
        String[] lines = new String[maxLines];

        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(fileName))) {
            String line;
            while ((line = br.readLine()) != null && count[0] < maxLines) {
                lines[count[0]] = line;
                count[0]++;
            }
        } catch (IOException e) {
            throw new DataFileException(
                "Could not read data file \"" + fileName + "\": " + e.getMessage());
        }
        return lines;
    }

    /**
     * Writes an array of lines to a .txt file (one line per entry, using the
     * first 'lineCount' entries). Throws DataFileException when writing fails.
     */
    public void writeLines(String fileName, String[] lines, int lineCount) throws DataFileException {
        if (lines == null || lineCount < 0 || lineCount > lines.length) {
            throw new DataFileException(
                "Cannot write \"" + fileName + "\": invalid line data (count=" + lineCount + ").");
        }
        try (java.io.PrintWriter pw = new java.io.PrintWriter(new java.io.FileWriter(fileName))) {
            for (int i = 0; i < lineCount; i++) {
                pw.println(lines[i]);
            }
        } catch (IOException e) {
            throw new DataFileException(
                "Could not write data file \"" + fileName + "\": " + e.getMessage());
        }
    }
}
