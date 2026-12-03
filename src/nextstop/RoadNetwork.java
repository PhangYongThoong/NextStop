package nextstop;

import java.io.IOException;

/**
 * Member 2 - RoadNetwork.java
 *
 * Loads the campus road network (data/roads.txt, lines "fromId|toId|km") plus
 * an optional stop-coordinate file (lines "stopId|lat|lon") and finds the
 * SHORTEST road route between two stops with Dijkstra's algorithm - the same
 * technique Google Maps navigation uses - implemented with plain arrays only
 * (no Java Collections), matching the WIX1002 rules.
 *
 * Dijkstra idea (beginner version):
 *   dist[i]  = shortest known distance (km) from the start stop to stop i
 *   done[i]  = true when stop i's final shortest distance is settled
 *   prev[i]  = the stop we came from on that shortest path (to rebuild it)
 * Repeat: pick the unfinished stop with the smallest dist, mark it done,
 * relax all its neighbours. Then walk prev[] backwards from the destination
 * to rebuild the route.
 */
public class RoadNetwork {

    // ----- road graph (adjacency matrix + node list, all plain arrays) -----
    private String[] nodeIds = new String[200];
    private int nodeCount = 0;
    private double[][] km = new double[200][200];   // 0 = no direct road

    // ----- stop coordinates for map drawing -----
    private String[] coordIds = new String[200];
    private double[] lats = new double[200];
    private double[] lons = new double[200];
    private int coordCount = 0;

    public static final double INF = 1e18;

    /**
     * Loads roads.txt. Throws DataFileException when the file cannot be read
     * (wrapping the original IOException) or a line is malformed.
     */
    public void loadRoads(String fileName) throws DataFileException {
        int[] count = new int[1];
        String[] lines;
        try {
            lines = new NextStopFileHelper().readLines(fileName, 500, count);
        } catch (DataFileException e) {
            throw new DataFileException("Road network file problem: " + e.getMessage());
        }
        for (int i = 0; i < count[0]; i++) {
            String line = lines[i];
            if (line == null || line.trim().isEmpty()) continue;
            String[] p = line.split("\\|");
            if (p.length < 3) {
                throw new DataFileException("Bad road line " + (i + 1) + " in " + fileName + ": " + line);
            }
            int a = nodeIndex(p[0]);
            int b = nodeIndex(p[1]);
            double d = Double.parseDouble(p[2]);
            km[a][b] = d;
            km[b][a] = d; // roads are two-way
        }
    }

    /**
     * Loads the optional stop coordinate file ("stopId|lat|lon").
     * If the file is missing the map dialog simply falls back to a schematic
     * (non-geographic) view, so a missing file is not fatal here.
     */
    public void loadCoordinates(String fileName) throws DataFileException {
        try {
            int[] count = new int[1];
            String[] lines = new NextStopFileHelper().readLines(fileName, 500, count);
            for (int i = 0; i < count[0]; i++) {
                String[] p = lines[i].split("\\|");
                if (p.length < 3) continue;
                coordIds[coordCount] = p[0];
                lats[coordCount] = Double.parseDouble(p[1]);
                lons[coordCount] = Double.parseDouble(p[2]);
                coordCount++;
            }
        } catch (DataFileException e) {
            // Coordinates are optional: leave coordCount = 0.
        }
        if (coordCount <= 0) {
            throw new DataFileException(
                "No stop coordinates loaded (missing or empty \"" + fileName + "\").");
        }
    }

    /** Finds (or appends) the array index of a stop id in the node list. */
    private int nodeIndex(String id) {
        for (int i = 0; i < nodeCount; i++) {
            if (nodeIds[i].equals(id)) return i;
        }
        nodeIds[nodeCount] = id;
        return nodeCount++;
    }

    /**
     * Adds one road segment between two stops (used when another package
     * builds the network in memory instead of loading roads.txt).
     * Silently ignored if a road between the pair already exists.
     */
    public void addRoad(String fromId, String toId, double distanceKm) {
        if (distanceKm <= 0) return;
        int a = nodeIndex(fromId);
        int b = nodeIndex(toId);
        if (km[a][b] == 0) {
            km[a][b] = distanceKm;
            km[b][a] = distanceKm;
        }
    }

    /** Adds one stop's GPS coordinate (used when coordinates come from memory). */
    public void addStopCoordinate(String stopId, double lat, double lon) {
        for (int i = 0; i < coordCount; i++) {
            if (coordIds[i].equals(stopId)) return; // already known
        }
        coordIds[coordCount] = stopId;
        lats[coordCount] = lat;
        lons[coordCount] = lon;
        coordCount++;
    }

    private int indexOfNode(String id) {
        if (id == null) return -1;
        for (int i = 0; i < nodeCount; i++) {
            if (nodeIds[i].equals(id)) return i;
        }
        return -1;
    }

    /** Latitude of a stop id, or NaN when coordinates were not loaded. */
    public double getLat(String stopId) {
        for (int i = 0; i < coordCount; i++) {
            if (coordIds[i].equals(stopId)) return lats[i];
        }
        return Double.NaN;
    }

    /** Longitude of a stop id, or NaN when coordinates were not loaded. */
    public double getLon(String stopId) {
        for (int i = 0; i < coordCount; i++) {
            if (coordIds[i].equals(stopId)) return lons[i];
        }
        return Double.NaN;
    }

    public boolean hasCoordinates() { return coordCount > 0; }

    /**
     * Builds a RoadNetwork from an in-memory road list (e.g. taken from
     * another package's TransitSystem roads). roadTriples must contain
     * "fromId|toId|km" strings; coords must contain "id|lat|lon|name|lat|lon"
     * style lines is NOT expected - pass separate arrays instead:
     * stopIds, lats, lons (all same length).
     */
    public static RoadNetwork fromMemory(String[] roadTriples, int roadCount,
                                         String[] stopIds, double[] lats, double[] lons,
                                         int stopCount) {
        RoadNetwork net = new RoadNetwork();
        try {
            net.loadRoadsFromArray(roadTriples, roadCount);
        } catch (Exception e) {
            // Caller-supplied data; ignore malformed lines.
        }
        for (int i = 0; i < stopCount; i++) {
            net.addStopCoordinate(stopIds[i], lats[i], lons[i]);
        }
        return net;
    }

    /** Loads roads from an in-memory array of "fromId|toId|km" strings. */
    public void loadRoadsFromArray(String[] lines, int count) throws DataFileException {
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            if (line == null || line.trim().isEmpty()) continue;
            String[] p = line.split("\\|");
            if (p.length < 3) continue;
            int a = nodeIndex(p[0]);
            int b = nodeIndex(p[1]);
            double d = Double.parseDouble(p[2]);
            km[a][b] = d;
            km[b][a] = d;
        }
    }

    public int getNodeCount() { return nodeCount; }
    public String getNodeId(int i) { return nodeIds[i]; }
    public double getRoadKm(int a, int b) { return km[a][b]; }

    /**
     * Dijkstra's shortest path between two stops by stop id.
     *
     * Returns the route as a String[] of stop ids from start to destination
     * (null when either stop is unknown or not connected), and reports the
     * total kilometres through outKm[0].
     */
    public String[] shortestPath(String fromId, String toId, double[] outKm) {
        outKm[0] = 0.0;
        int s = indexOfNode(fromId);
        int t = indexOfNode(toId);
        if (s < 0 || t < 0) return null;

        int n = nodeCount;
        double[] dist = new double[n];
        boolean[] done = new boolean[n];
        int[] prev = new int[n];

        for (int i = 0; i < n; i++) {
            dist[i] = INF;
            done[i] = false;
            prev[i] = -1;
        }
        dist[s] = 0.0;

        for (int round = 0; round < n; round++) {
            // Pick the unfinished stop with the smallest known distance.
            int best = -1;
            for (int i = 0; i < n; i++) {
                if (!done[i] && (best == -1 || dist[i] < dist[best])) best = i;
            }
            if (best == -1 || dist[best] >= INF) break; // rest unreachable
            done[best] = true;

            // Relax every neighbour of 'best'.
            for (int v = 0; v < n; v++) {
                double w = km[best][v];
                if (w > 0 && dist[best] + w < dist[v]) {
                    dist[v] = dist[best] + w;
                    prev[v] = best;
                }
            }
        }

        if (dist[t] >= INF) return null; // not connected

        // Rebuild the path by walking prev[] backwards, then reverse it.
        String[] tmp = new String[n];
        int len = 0;
        for (int at = t; at != -1; at = prev[at]) {
            tmp[len++] = nodeIds[at];
        }
        String[] path = new String[len];
        for (int i = 0; i < len; i++) {
            path[i] = tmp[len - 1 - i];
        }
        outKm[0] = dist[t];
        return path;
    }

    /**
     * Kilometres along the campus LOOP (following stop order in the given
     * direction) from stop fromId until toId is reached - the "on-route"
     * distance to compare the shortcut against.
     */
    public double loopDistance(String fromId, String toId, BusStop[] stops, int stopCount,
                               boolean counterClockwise) {
        // Locate both stops in the loop arrays.
        int start = -1, target = -1;
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopId().equals(fromId)) start = i;
            if (stops[i].getStopId().equals(toId)) target = i;
        }
        if (start < 0 || target < 0) return -1.0;
        double total = 0.0;
        int idx = start;
        for (int step = 0; step < stopCount; step++) {
            idx = counterClockwise ? (idx - 1 + stopCount) % stopCount : (idx + 1) % stopCount;
            total += stops[idx].getDistanceFromPrevKm();
            if (idx == target) break;
        }
        return total;
    }
}
