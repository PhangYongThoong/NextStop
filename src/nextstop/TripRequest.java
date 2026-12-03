package nextstop;

/** One student's request to travel from a pickup stop to a dropoff stop. */
public class TripRequest {
    public static final String STATUS_WAITING = "WAITING";
    public static final String STATUS_ONBOARD = "ONBOARD";
    public static final String STATUS_COMPLETED = "COMPLETED";

    private String requestId;
    private String studentMatric;
    private String pickupStopId;
    private String dropoffStopId;
    private String assignedBusId; // "" while still WAITING
    private String status;

    public TripRequest(String requestId, String studentMatric, String pickupStopId, String dropoffStopId) {
        if (requestId == null || requestId.trim().isEmpty()) {
            throw new IllegalArgumentException("Request id cannot be blank.");
        }
        if (studentMatric == null || studentMatric.trim().isEmpty()) {
            throw new IllegalArgumentException("Student matric number cannot be blank.");
        }
        if (pickupStopId == null || pickupStopId.trim().isEmpty()
                || dropoffStopId == null || dropoffStopId.trim().isEmpty()) {
            throw new IllegalArgumentException("Pickup and dropoff stops must be given.");
        }
        if (pickupStopId.equals(dropoffStopId)) {
            throw new IllegalArgumentException("Pickup and dropoff stops must be different.");
        }
        this.requestId = requestId;
        this.studentMatric = studentMatric;
        this.pickupStopId = pickupStopId;
        this.dropoffStopId = dropoffStopId;
        this.assignedBusId = "";
        this.status = STATUS_WAITING;
    }

    /** Rebuild a request from a saved line: requestId|studentMatric|pickupStopId|dropoffStopId|assignedBusId|status */
    public static TripRequest fromFileString(String line) {
        String[] parts = line.split("\\|");
        TripRequest r = new TripRequest(parts[0], parts[1], parts[2], parts[3]);
        r.assignedBusId = parts[4];
        r.status = parts[5];
        return r;
    }

    public String getRequestId() { return requestId; }
    public String getStudentMatric() { return studentMatric; }
    public String getPickupStopId() { return pickupStopId; }
    public String getDropoffStopId() { return dropoffStopId; }

    public String getAssignedBusId() { return assignedBusId; }
    public void setAssignedBusId(String assignedBusId) { this.assignedBusId = assignedBusId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String toFileString() {
        return requestId + "|" + studentMatric + "|" + pickupStopId + "|" + dropoffStopId
                + "|" + assignedBusId + "|" + status;
    }

    @Override
    public String toString() {
        return requestId + " [" + studentMatric + "] " + pickupStopId + " -> " + dropoffStopId
                + " bus=" + assignedBusId + " (" + status + ")";
    }
}
