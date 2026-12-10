package smarttransit;

/** One ride request made by a passenger. */
public class Booking {
    public static final String CONFIRMED = "CONFIRMED";
    public static final String BOARDED = "BOARDED";
    public static final String COMPLETED = "COMPLETED";
    public static final String CANCELLED = "CANCELLED";
    /** Second leg of a trip with a change at UM Central: waits until the first leg is completed. */
    public static final String WAITING = "WAITING";
    /** The passenger was not at the stop: the driver marked them as a no-show and their seat was freed. */
    public static final String NO_SHOW = "NO_SHOW";

    private String bookingId;
    private String passengerId;
    private String pickupStopId;
    private String dropoffStopId;
    private String busPlate;
    private String status;
    private int etaMinutes;
    private String createdAt;
    private String note;
    private String nextLeg = ""; // booking ID of the connecting trip, or "" if none
    // The bus's driving clock when the trip was booked and when the passenger boarded (-1 = unknown, not saved)
    private double bookedClock = -1;
    private double boardedClock = -1;

    public Booking(String bookingId, String passengerId, String pickupStopId, String dropoffStopId,
                   String busPlate, String status, int etaMinutes, String createdAt, String note) {
        this.bookingId = bookingId;
        this.passengerId = passengerId;
        this.pickupStopId = pickupStopId;
        this.dropoffStopId = dropoffStopId;
        this.busPlate = busPlate;
        this.status = status;
        this.etaMinutes = etaMinutes;
        this.createdAt = createdAt;
        this.note = note == null ? "" : note;
    }

    public String getBookingId() { return bookingId; }
    public String getPassengerId() { return passengerId; }
    public String getPickupStopId() { return pickupStopId; }
    public String getDropoffStopId() { return dropoffStopId; }
    public String getBusPlate() { return busPlate; }
    public String getStatus() { return status; }
    public int getEtaMinutes() { return etaMinutes; }
    public String getCreatedAt() { return createdAt; }
    public String getNote() { return note; }

    public String getNextLeg() { return nextLeg; }

    public void setStatus(String status) { this.status = status; }
    public void setNextLeg(String nextLeg) { this.nextLeg = nextLeg == null ? "" : nextLeg; }
    public void setBusPlate(String busPlate) { this.busPlate = busPlate; }
    public void setDropoffStopId(String stopId) { this.dropoffStopId = stopId; }
    public void setEtaMinutes(int etaMinutes) { this.etaMinutes = etaMinutes; }
    public void setNote(String note) { this.note = note == null ? "" : note; }

    /** CONFIRMED or BOARDED bookings are "active" (they hold a seat on a bus). */
    public boolean isActive() {
        return CONFIRMED.equals(status) || BOARDED.equals(status);
    }

    /** Active, or a connecting trip still waiting for its first leg. */
    public boolean isOpen() {
        return isActive() || WAITING.equals(status);
    }

    /** Number part of the ID, e.g. BK1002 -> 1002 (used to continue numbering after a reload). */
    public int getNumber() {
        try {
            return Integer.parseInt(bookingId.substring(2));
        } catch (Exception e) {
            return 0;
        }
    }

    /** id|passenger|pickup|dropoff|plate|status|etaMin|createdAt|note|nextLeg|beBy */
    public String toFileString() {
        return bookingId + "|" + passengerId + "|" + pickupStopId + "|" + dropoffStopId + "|" + busPlate
                + "|" + status + "|" + etaMinutes + "|" + createdAt + "|" + note + "|" + nextLeg + "|" + beBy;
    }

    // ---------- promised pickup time (saved) ----------
    // "Be at the stop by": the earliest time the bus can reach the pickup (all shortcuts taken), as
    // milliseconds since 1970; 0 = no promise (older bookings).
    private long beBy = 0;
    private int earlyCount = 0;           // how many times the bus got earlier (not saved; the website notifies once per change)
    public long getBeBy() { return beBy; }
    public void setBeBy(long millis) { beBy = millis; }
    public int getEarlyCount() { return earlyCount; }
    public void movedEarlier() { earlyCount++; }

    public double getBookedClock() { return bookedClock; }
    public void setBookedClock(double t) { bookedClock = t; }
    public double getBoardedClock() { return boardedClock; }
    public void setBoardedClock(double t) { boardedClock = t; }

    // ---------- boarding check (not saved to file) ----------
    // checkIn: "" = not checked in, LOCATION, CODE, SIM (simulated rider) or CONFIRMED (answered later)
    private String checkIn = "";
    private int distanceMetres = -1;      // last phone distance from the pickup, -1 = no location
    private boolean unconfirmed = false;  // after a camera mismatch nobody could tell if this rider is on board
    private String askType = "";          // "" or BOARD ("are you on the bus?") or DROP ("getting off at X?")
    private long askDeadline = 0;
    private long noShowAt = 0;            // when an unconfirmed rider became a no-show (driver card shows it for 2 minutes)
    public long getNoShowAt() { return noShowAt; }
    public void setNoShowAt(long t) { noShowAt = t; }

    public String getCheckIn() { return checkIn; }
    public void setCheckIn(String how) { checkIn = how; }
    public boolean isCheckedIn() { return !checkIn.isEmpty(); }
    public int getDistanceMetres() { return distanceMetres; }
    public void setDistanceMetres(int m) { distanceMetres = m; }
    public boolean isUnconfirmed() { return unconfirmed; }
    public void setUnconfirmed(boolean u) { unconfirmed = u; }
    public String getAskType() { return askType; }
    public long getAskDeadline() { return askDeadline; }
    public void ask(String type, long deadline) { askType = type; askDeadline = deadline; }
    public void clearAsk() { askType = ""; askDeadline = 0; }
}
