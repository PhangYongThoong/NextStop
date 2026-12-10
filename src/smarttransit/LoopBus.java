package smarttransit;

/**
 * A NextStop shuttle bus that circulates on one direction of the campus loop
 * (Loop A = clockwise, Loop B = counter-clockwise). Abstract: every bus is either a
 * StandardLoopBus or an ExpressLoopBus, which override the abstract methods
 * below (polymorphism). TransitSystem only ever calls the LoopBus methods.
 *
 * onboard  = passengers physically on the bus (set by the CCTV simulator or by boarding)
 * reserved = seats held by CONFIRMED bookings that have not boarded yet
 * The bus is FULL when onboard + reserved reaches capacity (capacity lock).
 *
 * The GPS fields are only used to show the bus on the live map. Routing still
 * works stop by stop using currentStopId.
 */
public abstract class LoopBus {
    public static final String ACTIVE = "ACTIVE";
    public static final String OUT_OF_SERVICE = "OUT_OF_SERVICE";

    private String busId;
    private String plateNumber;
    private int capacity;
    private int onboard;
    private int reserved;
    private String status;
    private String currentStopId;
    private String routeCode; // loop this bus runs: "A" (clockwise) or "B" (counter-clockwise)

    // Live GPS (not saved to file)
    private double gpsLat;
    private double gpsLon;
    private long gpsTime; // System.currentTimeMillis() of last GPS fix, 0 = never

    // Last stop the bus served (start of the current drive, not saved to file)
    private String segmentFrom;
    /** The stops of the road driven on the bus's last move (for the map animation; not saved to the file). */
    private String[] lastLeg = new String[0];
    /** Simulation only: the bus is still driving its last (long) leg until this time, so it waits before moving again. */
    private long busyUntil;
    // Shortcut advisory: the stop the driver took a shortcut to, or the stop they chose to stay on route for
    private String shortcutTo;
    private String declinedTo;
    // Driving clock: minutes this bus has driven and stopped since the program started (not saved).
    // Used to measure how long passengers wait and ride, in the same minutes as the ETAs.
    private double driveMinutes;
    // Last CCTV cross-check (not saved): what the camera counted vs the boarding/alighting tally
    private int cctvCount = -1;      // -1 = no camera reading yet
    // Boarding check at the stop the bus is at (not saved)
    private String busCode = "";     // 4-digit code on the driver's screen, new at every stop
    private String checkPhase = "";  // "", MATCH, ASK, READY, UNCONFIRMED, DONE
    private int checkMissing = 0;    // how many fewer people the camera counted than the tally
    private long checkDeadline = 0;
    private int checkCount = 0;      // riders shown in the result (READY / UNCONFIRMED / DONE)
    private int tallyCount = -1;
    private String cctvTime = "";

    public LoopBus(String busId, String plateNumber, int capacity, int onboard, String status, String currentStopId,
               String routeCode) {
        this.routeCode = routeCode;
        this.busId = busId;
        this.plateNumber = plateNumber;
        this.capacity = capacity;
        this.onboard = onboard;
        this.status = status;
        this.currentStopId = currentStopId;
    }

    // ---------- behaviour that each kind of bus overrides ----------

    /** "STANDARD" or "EXPRESS", saved as the 8th field of buses.txt. */
    public abstract String getBusType();

    /** Average speed used for ETAs, in km/h. */
    public abstract double getSpeedKmh();

    /** Minutes lost at each stop the bus passes (slowing down, doors, traffic). */
    public abstract double getMinutesPerStop();

    /** A shortcut advisory is only offered when it saves at least this many km. */
    public abstract double getMinShortcutKm();

    /** Creates the right kind of bus from its type name (used when loading and adding buses). */
    public static LoopBus create(String type, String busId, String plateNumber, int capacity, int onboard, String status,
                                 String currentStopId, String routeCode) throws InvalidInputException {
        String t = type == null || type.trim().isEmpty() ? StandardLoopBus.TYPE : type.trim().toUpperCase();
        if (t.equals(StandardLoopBus.TYPE))
            return new StandardLoopBus(busId, plateNumber, capacity, onboard, status, currentStopId, routeCode);
        if (t.equals(ExpressLoopBus.TYPE))
            return new ExpressLoopBus(busId, plateNumber, capacity, onboard, status, currentStopId, routeCode);
        throw new InvalidInputException("Unknown bus type " + type + " (use STANDARD or EXPRESS).");
    }

    public String getBusId() { return busId; }
    public String getPlateNumber() { return plateNumber; }
    public int getCapacity() { return capacity; }
    public int getOnboard() { return onboard; }
    public int getReserved() { return reserved; }
    public String getStatus() { return status; }
    public String getCurrentStopId() { return currentStopId; }
    public String getRouteCode() { return routeCode; }
    public boolean isActive() { return ACTIVE.equals(status); }

    public void setOnboard(int onboard) { this.onboard = onboard; }
    public void setReserved(int reserved) { this.reserved = reserved; }
    public void setStatus(String status) { this.status = status; }
    public void setCurrentStopId(String currentStopId) { this.currentStopId = currentStopId; }
    public String getSegmentFrom() { return segmentFrom; }
    public void setSegmentFrom(String stopId) { this.segmentFrom = stopId; }
    public String[] getLastLeg() { return lastLeg; }
    public void setLastLeg(String[] stopIds) { this.lastLeg = stopIds == null ? new String[0] : stopIds; }
    public long getBusyUntil() { return busyUntil; }
    public void setBusyUntil(long millis) { this.busyUntil = millis; }
    public String getShortcutTo() { return shortcutTo; }
    public void setShortcutTo(String stopId) { this.shortcutTo = stopId; }
    public String getDeclinedTo() { return declinedTo; }
    public double getDriveMinutes() { return driveMinutes; }
    public int getCctvCount() { return cctvCount; }
    public String getBusCode() { return busCode; }
    public void setBusCode(String code) { busCode = code; }
    public String getCheckPhase() { return checkPhase; }
    public int getCheckMissing() { return checkMissing; }
    public long getCheckDeadline() { return checkDeadline; }
    public int getCheckCount() { return checkCount; }
    public void setCheck(String phase, int missing, long deadline, int count) {
        checkPhase = phase; checkMissing = missing; checkDeadline = deadline; checkCount = count;
    }
    public int getTallyCount() { return tallyCount; }
    public String getCctvTime() { return cctvTime; }
    public void setCctvCheck(int camera, int tally, String time) { cctvCount = camera; tallyCount = tally; cctvTime = time; }
    /** Camera minus tally: positive = more people than the tally (unbooked riders), negative = fewer. */
    public int getCctvDifference() { return cctvCount < 0 ? 0 : cctvCount - tallyCount; }
    public void addDriveMinutes(double minutes) { driveMinutes += minutes; }
    public void setDeclinedTo(String stopId) { this.declinedTo = stopId; }

    /** Capacity lock: CCTV count plus reserved seats reach capacity. */
    public boolean isFull() {
        return onboard + reserved >= capacity;
    }

    public int getFreeSeats() {
        int free = capacity - onboard - reserved;
        return free < 0 ? 0 : free;
    }

    /** Percentage of capacity in use (on board + reserved), 0-100. */
    public int getLoadPercent() {
        if (capacity <= 0) return 100;
        int pct = (onboard + reserved) * 100 / capacity;
        return pct > 100 ? 100 : pct;
    }

    public void reserveSeat() { reserved++; }

    public void releaseSeat() {
        if (reserved > 0) reserved--;
    }

    /** A passenger with a reservation gets on the bus. */
    public void boardOne() {
        if (reserved > 0) reserved--;
        onboard++;
    }

    /** A passenger gets off the bus. */
    public void dropOne() {
        if (onboard > 0) onboard--;
    }

    // ---------- live GPS ----------
    public void setGps(double lat, double lon, long time) {
        gpsLat = lat;
        gpsLon = lon;
        gpsTime = time;
    }

    public double getGpsLat() { return gpsLat; }
    public double getGpsLon() { return gpsLon; }
    public long getGpsTime() { return gpsTime; }

    /** True when a GPS fix arrived in the last 30 seconds. */
    public boolean isGpsLive() {
        return gpsTime > 0 && System.currentTimeMillis() - gpsTime < 30000;
    }

    /** busId|plate|capacity|onboard|status|currentStopId|routeCode|busType */
    public String toFileString() {
        return busId + "|" + plateNumber + "|" + capacity + "|" + onboard + "|" + status + "|" + currentStopId
                + "|" + routeCode + "|" + getBusType();
    }

    @Override
    public String toString() {
        return plateNumber + " (" + (onboard + reserved) + "/" + capacity + ", " + status + ")";
    }
}
