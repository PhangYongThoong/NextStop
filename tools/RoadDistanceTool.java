import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * One-off build tool (not part of the app).
 * Reads data/stops.txt and data/roads.txt, asks the public OSRM routing
 * server for the real driving distance between every connected pair of
 * stops, and writes the distances back to data/roads.txt in km.
 * Like the app, it uses only plain arrays (no Collections).
 *
 * Run from the project root:
 *   javac tools/RoadDistanceTool.java
 *   java -cp tools RoadDistanceTool
 * Needs an internet connection. A backup of the old roads.txt is kept
 * as roads.txt.bak. Copy the result to seed/roads.txt too, so reset-data keeps it.
 */
public class RoadDistanceTool {

    static String[] stopIds = new String[500];
    static double[] lats = new double[500];
    static double[] lons = new double[500];
    static int stopCount = 0;

    public static void main(String[] args) throws Exception {
        File stopsFile = new File("data/stops.txt");
        File roadsFile = new File("data/roads.txt");

        // load stops
        String[] stopLines = readLines(stopsFile);
        for (int i = 0; i < stopLines.length; i++) {
            String[] p = stopLines[i].split("\\|");
            stopIds[stopCount] = p[0].trim();
            lats[stopCount] = Double.parseDouble(p[2].trim());
            lons[stopCount] = Double.parseDouble(p[3].trim());
            stopCount++;
        }
        System.out.println("Loaded " + stopCount + " stops.");

        // backup old roads.txt
        Files.copy(roadsFile.toPath(), new File("data/roads.txt.bak").toPath(), StandardCopyOption.REPLACE_EXISTING);

        // rewrite each road with the OSRM driving distance
        String[] roads = readLines(roadsFile);
        String[] out = new String[roads.length];
        for (int r = 0; r < roads.length; r++) {
            String[] p = roads[r].split("\\|");
            String from = p[0].trim();
            String to = p[1].trim();
            double km = osrmKm(indexOf(from), indexOf(to));
            if (km < 0) {
                System.out.println("FAILED " + from + " -> " + to + ", keeping old value " + p[2]);
                out[r] = from + "|" + to + "|" + p[2];
            } else {
                System.out.printf("%s -> %s : %.2f km (was %s)%n", from, to, km, p[2]);
                out[r] = from + "|" + to + "|" + String.format(java.util.Locale.US, "%.2f", km);
            }
        }

        try (PrintWriter w = new PrintWriter(new FileWriter(roadsFile))) {
            for (int r = 0; r < out.length; r++) w.println(out[r]);
        }
        System.out.println("Done. " + out.length + " roads written to data/roads.txt (backup: roads.txt.bak).");
    }

    /** All non-empty lines of a file, in a plain array. */
    static String[] readLines(File f) throws IOException {
        String[] lines = new String[50];
        int n = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(f, StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (n == lines.length) {
                    String[] bigger = new String[lines.length * 2];
                    for (int i = 0; i < n; i++) bigger[i] = lines[i];
                    lines = bigger;
                }
                lines[n++] = line;
            }
        }
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = lines[i];
        return result;
    }

    static int indexOf(String id) {
        for (int i = 0; i < stopCount; i++) if (stopIds[i].equals(id)) return i;
        return -1;
    }

    /** Real driving distance in km from OSRM, or -1 if the request fails. */
    static double osrmKm(int a, int b) throws IOException {
        String url = "https://router.project-osrm.org/route/v1/driving/"
                + lons[a] + "," + lats[a] + ";" + lons[b] + "," + lats[b] + "?overview=false";
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = in.readLine()) != null) sb.append(l);
        }
        String json = sb.toString();
        int i = json.indexOf("\"distance\":");
        if (i < 0 || json.contains("\"code\":\"NoRoute\"")) return -1;
        int start = i + "\"distance\":".length();
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '.')) end++;
        return Double.parseDouble(json.substring(start, end)) / 1000.0;
    }
}
