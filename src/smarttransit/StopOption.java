package smarttransit;

/**
 * One answer of the Compare Nearby Stops tool: if the student walks to this
 * stop, which bus they can catch and when they reach their destination.
 * All times are minutes from now.
 */
public class StopOption {
    private String stopId;
    private int walkMinutes;
    private String plate;        // bus to catch, or null when no bus with a free seat can be caught
    private String loopCode;     // loop A or B
    private int busArrives;      // when that bus reaches the stop
    private int rideMinutes;     // from the stop to the destination
    private int freeSeats;

    public StopOption(String stopId, int walkMinutes, String plate, String loopCode, int busArrives, int rideMinutes,
                      int freeSeats) {
        this.stopId = stopId;
        this.walkMinutes = walkMinutes;
        this.plate = plate;
        this.loopCode = loopCode;
        this.busArrives = busArrives;
        this.rideMinutes = rideMinutes;
        this.freeSeats = freeSeats;
    }

    public String getStopId() { return stopId; }
    public int getWalkMinutes() { return walkMinutes; }
    public String getPlate() { return plate; }
    public String getLoopCode() { return loopCode; }
    public int getBusArrives() { return busArrives; }
    public int getRideMinutes() { return rideMinutes; }
    public int getFreeSeats() { return freeSeats; }
    public boolean hasBus() { return plate != null; }

    /** Minutes from now until the student reaches the destination, or -1 if no bus can be caught. */
    public int getArriveMinutes() { return hasBus() ? busArrives + rideMinutes : -1; }

    /** Waiting at the stop after walking there. */
    public int getWaitAtStop() { return hasBus() ? busArrives - walkMinutes : -1; }

    /** True when this option gets the student there sooner (more free seats breaks a tie). */
    public boolean isBetterThan(StopOption other) {
        if (other == null || !other.hasBus()) return hasBus();
        if (!hasBus()) return false;
        if (getArriveMinutes() != other.getArriveMinutes()) return getArriveMinutes() < other.getArriveMinutes();
        return freeSeats > other.freeSeats;
    }
}
