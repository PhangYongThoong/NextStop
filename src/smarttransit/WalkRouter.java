package smarttransit;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Walking route from the passenger's phone location to their pickup stop, like a maps app.
 * It asks the free OpenStreetMap foot-routing service (OSRM) with HttpURLConnection and reads the
 * reply with String methods (no JSON library). Without internet it falls back to a straight line,
 * with the distance increased by 30% for the usual detours of walking paths.
 * Results are plain arrays: points[i] = {lat, lon}.
 */
public class WalkRouter {
    public static final double WALK_METRES_PER_MINUTE = 80.0;   // about 4.8 km/h
    private static final String SERVICE = "https://routing.openstreetmap.de/routed-foot/route/v1/driving/";

    private double metres;
    private double[][] points;
    private boolean onRoads;      // true = real footpaths from the service, false = straight-line estimate

    private WalkRouter(double metres, double[][] points, boolean onRoads) {
        this.metres = metres;
        this.points = points;
        this.onRoads = onRoads;
    }

    public double getMetres() { return metres; }
    public double[][] getPoints() { return points; }
    public boolean isOnRoads() { return onRoads; }

    /** Minutes of walking, at least 1. */
    public int getMinutes() { return Math.max(1, (int) Math.ceil(metres / WALK_METRES_PER_MINUTE)); }

    /** The walking route between two points (never null). */
    public static WalkRouter route(double fromLat, double fromLon, double toLat, double toLon) {
        try {
            WalkRouter r = fromService(fromLat, fromLon, toLat, toLon);
            if (r != null) return r;
        } catch (Exception e) {
            // no internet or the service is down: use the straight-line estimate below
        }
        double straight = TransitSystem.metresBetween(fromLat, fromLon, toLat, toLon);
        return new WalkRouter(straight * 1.3, new double[][] { { fromLat, fromLon }, { toLat, toLon } }, false);
    }

    private static WalkRouter fromService(double fromLat, double fromLon, double toLat, double toLon) throws Exception {
        String url = SERVICE + fromLon + "," + fromLat + ";" + toLon + "," + toLat + "?overview=full&geometries=geojson";
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(3000);
        conn.setReadTimeout(4000);
        conn.setRequestProperty("User-Agent", "NextStop-UM-student-project");
        try {
            if (conn.getResponseCode() != 200) return null;
            String json = readAll(conn.getInputStream());
            // "distance":290.4 (the first one belongs to the first route)
            int d = json.indexOf("\"distance\":");
            int c = json.indexOf("\"coordinates\":[");
            if (d < 0 || c < 0) return null;
            int dEnd = d + 11;
            while (dEnd < json.length() && "0123456789.".indexOf(json.charAt(dEnd)) >= 0) dEnd++;
            double metres = Double.parseDouble(json.substring(d + 11, dEnd));
            // coordinates: [[lon,lat],[lon,lat],...]
            int start = c + "\"coordinates\":[".length();
            int end = json.indexOf("]]", start);
            if (end < 0) return null;
            String[] pairs = json.substring(start, end + 1).split("\\],\\[");
            double[][] pts = new double[pairs.length][];
            for (int i = 0; i < pairs.length; i++) {
                String p = pairs[i].replace("[", "").replace("]", "");
                int comma = p.indexOf(',');
                double lon = Double.parseDouble(p.substring(0, comma).trim());
                double lat = Double.parseDouble(p.substring(comma + 1).trim());
                pts[i] = new double[] { lat, lon };
            }
            if (pts.length < 2) return null;
            return new WalkRouter(metres, pts, true);
        } finally {
            conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
        in.close();
        return buf.toString(StandardCharsets.UTF_8);
    }
}
