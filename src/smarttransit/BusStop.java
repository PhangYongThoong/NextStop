package smarttransit;

/** A shuttle stop on the UM campus. */
public class BusStop {
    private String stopId;
    private String name;
    private double latitude;
    private double longitude;

    public BusStop(String stopId, String name, double latitude, double longitude) {
        this.stopId = stopId;
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getStopId() { return stopId; }
    public String getName() { return name; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }

    /** stopId|name|latitude|longitude */
    public String toFileString() {
        return stopId + "|" + name + "|" + latitude + "|" + longitude;
    }

    @Override
    public String toString() {
        return stopId + " - " + name;
    }
}
