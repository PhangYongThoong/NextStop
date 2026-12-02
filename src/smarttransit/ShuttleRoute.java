package smarttransit;

/**
 * One direction of the NextStop campus loop: A (clockwise) or B
 * (counter-clockwise). It holds the stops in driving order; after the last
 * stop the bus continues to the first stop, round and round from 7:30 AM to
 * 10:00 PM. There is no timetable: buses only stop where someone is waiting
 * or getting off (demand-responsive stop-skipping).
 * Not to be confused with Route, which is the result of a shortest-path search.
 */
public class ShuttleRoute {
    private String code;
    private String name;
    private String[] stopIds;

    public ShuttleRoute(String code, String name, String[] stopIds) {
        this.code = code;
        this.name = name;
        this.stopIds = stopIds;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public int getStopCount() { return stopIds.length; }
    public String getStopId(int i) { return stopIds[i]; }

    /** Position of a stop in the loop, or -1 if this loop does not serve it. */
    public int indexOf(String stopId) {
        for (int i = 0; i < stopIds.length; i++) {
            if (stopIds[i].equalsIgnoreCase(stopId)) return i;
        }
        return -1;
    }

    public boolean serves(String stopId) {
        return indexOf(stopId) >= 0;
    }

    /**
     * True when a bus on this loop can take a passenger from `from` to `to`.
     * The loop never ends, so every pair of different stops on it is served;
     * a passenger may ride through UM Central.
     */
    public boolean servesTrip(String from, String to) {
        int a = indexOf(from);
        int b = indexOf(to);
        return a >= 0 && b >= 0 && a != b;
    }

    /** code|name|S01,S02,... */
    public String toFileString() {
        String stops = "";
        for (int i = 0; i < stopIds.length; i++) stops += (i > 0 ? "," : "") + stopIds[i];
        return code + "|" + name + "|" + stops;
    }

    /** Parses one routes.txt line. */
    public static ShuttleRoute fromFileString(String[] p) throws InvalidInputException {
        String[] stops = p[2].trim().split(",");
        if (stops.length < 2) throw new InvalidInputException("loop " + p[0] + " needs at least 2 stops");
        for (int i = 0; i < stops.length; i++) stops[i] = stops[i].trim();
        return new ShuttleRoute(p[0].trim(), p[1].trim(), stops);
    }
}
