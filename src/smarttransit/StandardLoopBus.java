package smarttransit;

/**
 * A normal NextStop shuttle: average campus speed, a short stop at every stop it
 * passes, and shortcut advisories only when a shortcut saves at least 1 km.
 */
public class StandardLoopBus extends LoopBus {
    public static final String TYPE = "STANDARD";

    public StandardLoopBus(String busId, String plateNumber, int capacity, int onboard, String status,
                           String currentStopId, String routeCode) {
        super(busId, plateNumber, capacity, onboard, status, currentStopId, routeCode);
    }

    @Override
    public String getBusType() { return TYPE; }

    @Override
    public double getSpeedKmh() { return 20.0; }

    @Override
    public double getMinutesPerStop() { return 1.0; }

    @Override
    public double getMinShortcutKm() { return 1.0; }
}
