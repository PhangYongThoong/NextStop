package nextstop;

/** One bus stop on the UM campus loop. */
public class BusStop {
    private String stopId;
    private String stopName;
    private double distanceFromPrevKm;
    private int waitingCount;
    private int alightingCount;

    public BusStop(String stopId, String stopName, double distanceFromPrevKm) {
        if (stopId == null || stopId.trim().isEmpty()) {
            throw new IllegalArgumentException("Stop id cannot be blank.");
        }
        if (stopName == null || stopName.trim().isEmpty()) {
            throw new IllegalArgumentException("Stop name cannot be blank.");
        }
        if (distanceFromPrevKm < 0) {
            throw new IllegalArgumentException("Distance cannot be negative.");
        }
        this.stopId = stopId;
        this.stopName = stopName;
        this.distanceFromPrevKm = distanceFromPrevKm;
        this.waitingCount = 0;
        this.alightingCount = 0;
    }

    /** Rebuild a stop from a saved line: stopId|stopName|distanceFromPrevKm|waitingCount|alightingCount */
    public static BusStop fromFileString(String line) {
        String[] parts = line.split("\\|");
        BusStop stop = new BusStop(parts[0], parts[1], Double.parseDouble(parts[2]));
        stop.waitingCount = Integer.parseInt(parts[3]);
        stop.alightingCount = Integer.parseInt(parts[4]);
        return stop;
    }

    public String getStopId() { return stopId; }
    public String getStopName() { return stopName; }
    public double getDistanceFromPrevKm() { return distanceFromPrevKm; }
    public void setDistanceFromPrevKm(double distanceFromPrevKm) {
        if (distanceFromPrevKm < 0) {
            throw new IllegalArgumentException("Distance cannot be negative.");
        }
        this.distanceFromPrevKm = distanceFromPrevKm;
    }

    public int getWaitingCount() { return waitingCount; }
    public void setWaitingCount(int waitingCount) {
        if (waitingCount < 0) {
            throw new IllegalArgumentException("Waiting count cannot be negative.");
        }
        this.waitingCount = waitingCount;
    }
    public void addWaiting(int n) { setWaitingCount(waitingCount + n); }

    public int getAlightingCount() { return alightingCount; }
    public void setAlightingCount(int alightingCount) {
        if (alightingCount < 0) {
            throw new IllegalArgumentException("Alighting count cannot be negative.");
        }
        this.alightingCount = alightingCount;
    }

    public String toFileString() {
        return stopId + "|" + stopName + "|" + distanceFromPrevKm + "|" + waitingCount + "|" + alightingCount;
    }

    @Override
    public String toString() {
        return stopId + " - " + stopName + " (waiting: " + waitingCount + ")";
    }
}
