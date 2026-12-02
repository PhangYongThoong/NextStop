import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * One-off build tool (not part of the app).
 * Reads data/stops.txt and data/roads.txt, asks the public OSRM routing
 * server for the real road shape between every connected pair of stops,
 * and writes web/road-geometry.json in the form:
 *   { "S01|S02": [[lat,lon],[lat,lon],...], ... }
 * The frontend draws each road along these points so lines follow the
 * actual streets instead of cutting through buildings.
 * Like the app, it uses only plain arrays (no Collections).
 *
 * Run from the project root:
 *   javac tools/RoadGeometryTool.java
 *   java -cp tools RoadGeometryTool
 * Needs an internet connection.
 */
public class RoadGeometryTool {

    static String[] stopIds = new String[500];
    static double[] lats = new double[500];
    static double[] lons = new double[500];
    static int stopCount = 0;

    public static void main(String[] args) throws Exception {
        String[] stopLines = RoadDistanceToolLines.read(new File("data/stops.txt"));
        for (int i = 0; i < stopLines.length; i++) {
            String[] p = stopLines[i].split("\\|");
            stopIds[stopCount] = p[0].trim();
            lats[stopCount] = Double.parseDouble(p[2].trim());
            lons[stopCount] = Double.parseDouble(p[3].trim());
            stopCount++;
        }
        System.out.println("Loaded " + stopCount + " stops.");

        String[] roads = RoadDistanceToolLines.read(new File("data/roads.txt"));

        StringBuilder json = new StringBuilder("{\n");
        int ok = 0;
        for (int r = 0; r < roads.length; r++) {
            String[] p = roads[r].split("\\|");
            int a = indexOf(p[0].trim());
            int b = indexOf(p[1].trim());
            // store BOTH driving directions: one-way streets can make the
            // path different each way, so the map draws the real route either way
            for (int dir = 0; dir < 2; dir++) {
                int from = dir == 0 ? a : b;
                int to = dir == 0 ? b : a;
                String key = stopIds[from] + "|" + stopIds[to];
                double[][] pts = osrmGeometry(from, to);
                if (pts == null) {
                    System.out.println("FAILED " + key + " - straight line will be used as fallback");
                    continue;
                }
                if (ok > 0) json.append(",\n");
                json.append("  \"").append(key).append("\":[");
                for (int i = 0; i < pts.length; i++) {
                    if (i > 0) json.append(',');
                    json.append('[').append(pts[i][0]).append(',').append(pts[i][1]).append(']'); // lat first (Leaflet order)
                }
                json.append(']');
                ok++;
                System.out.println(key + " : " + pts.length + " points");
                try { Thread.sleep(300); } catch (InterruptedException ie) { }
            }
            try { Thread.sleep(300); } catch (InterruptedException ie) { }
        }
        json.append("\n}\n");

        Files.write(new File("web/road-geometry.json").toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("Done. " + ok + " road directions (" + roads.length + " roads) written to web/road-geometry.json");
    }

    static int indexOf(String id) {
        for (int i = 0; i < stopCount; i++) if (stopIds[i].equals(id)) return i;
        return -1;
    }

    /** Real road shape as an array of [lat,lon] points from OSRM, or null if the request fails. */
    static double[][] osrmGeometry(int a, int b) throws IOException {
        String url = "https://router.project-osrm.org/route/v1/driving/"
                + lons[a] + "," + lats[a] + ";" + lons[b] + "," + lats[b]
                + "?overview=full&geometries=geojson";
        StringBuilder sb = new StringBuilder();
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(20000);
                int code = conn.getResponseCode();
                if (code != 200) {
                    System.out.println("  HTTP " + code + " (attempt " + attempt + ")");
                } else {
                    sb.setLength(0);
                    try (BufferedReader in = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String l;
                        while ((l = in.readLine()) != null) sb.append(l);
                    }
                    break;
                }
            } catch (IOException e) {
                System.out.println("  " + e.getMessage() + " (attempt " + attempt + ")");
            }
            try { Thread.sleep(1500); } catch (InterruptedException ie) { }
        }
        if (sb.length() == 0) return null;
        String json = sb.toString();
        if (json.contains("\"code\":\"NoRoute\"")) return null;
        int i = json.indexOf("\"coordinates\":[");
        if (i < 0) {
            System.out.println("  no coordinates in response, first 150 chars: "
                    + json.substring(0, Math.min(150, json.length())));
            return null;
        }
        int start = i + "\"coordinates\":[".length();
        // the coordinate list is nested ([[lon,lat],[lon,lat],...]), so find the ]
        // that closes the outer array by counting bracket depth
        int end = start;
        int depth = 1;
        for (int k = start; k < json.length(); k++) {
            char c = json.charAt(k);
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) { end = k; break; } }
        }
        // GeoJSON coordinates are [lon,lat] pairs; flatten to tokens and read two at a time
        String flat = json.substring(start, end).replace('[', ' ').replace(']', ' ').replace(',', ' ').trim();
        if (flat.isEmpty()) return null;
        String[] tokens = flat.split("\\s+");
        double[][] pts = new double[tokens.length / 2][];
        for (int t = 0; t + 1 < tokens.length; t += 2) {
            pts[t / 2] = new double[] { Double.parseDouble(tokens[t + 1]), Double.parseDouble(tokens[t]) };
        }
        return pts.length == 0 ? null : pts;
    }
}

/** Reads all non-empty lines of a file into a plain String array. */
class RoadDistanceToolLines {
    static String[] read(File f) throws IOException {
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
}
