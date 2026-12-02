package smarttransit;

/**
 * An express NextStop shuttle for busy hours: a little faster, quicker at each
 * stop, and it is offered shortcuts that save only 0.5 km, so it spends less
 * time on empty parts of the loop.
 */
public class ExpressLoopBus extends LoopBus {
    public static final String TYPE = "EXPRESS";

    public ExpressLoopBus(String busId, String plateNumber, int capacity, int onboard, String status,
                          String currentStopId, String routeCode) {
        super(busId, plateNumber, capacity, onboard, status, currentStopId, routeCode);
    }

    @Override
    public String getBusType() { return TYPE; }

    @Override
    public double getSpeedKmh() { return 24.0; }

    @Override
    public double getMinutesPerStop() { return 0.5; }

    @Override
    public double getMinShortcutKm() { return 0.5; }
}
