package nextstop;

/**
 * Central storage for all stops, buses and trip requests.
 * STRICT RULE: plain Java arrays + int counters only (no ArrayList/HashMap).
 * Every search/update is a simple for loop over the used part of the array.
 */
public class DataStorageManager {

    private BusStop[] stops;
    private int stopCount;

    private LoopBus[] buses;
    private int busCount;

    private TripRequest[] requests;
    private int requestCount;

    private int nextRequestNumber; // used to generate TR001, TR002, ...

    public DataStorageManager() {
        stops = new BusStop[100];
        stopCount = 0;
        buses = new LoopBus[50];
        busCount = 0;
        requests = new TripRequest[1000];
        requestCount = 0;
        nextRequestNumber = 1;
    }

    // ---------- ADD ----------

    public boolean addStop(BusStop stop) {
        if (stop == null || findStopById(stop.getStopId()) != null || stopCount >= stops.length) {
            return false; // null, duplicate id, or array full
        }
        stops[stopCount] = stop;
        stopCount++;
        return true;
    }

    public boolean addBus(LoopBus bus) {
        if (bus == null || findBusById(bus.getBusId()) != null || busCount >= buses.length) {
            return false;
        }
        buses[busCount] = bus;
        busCount++;
        return true;
    }

    public TripRequest addRequest(String studentMatric, String pickupStopId, String dropoffStopId) throws InvalidStopSelectionException, DataFileException {
        if (findStopById(pickupStopId) == null) {
            throw new InvalidStopSelectionException("Unknown pickup stop: " + pickupStopId);
        }
        if (findStopById(dropoffStopId) == null) {
            throw new InvalidStopSelectionException("Unknown dropoff stop: " + dropoffStopId);
        }
        if (pickupStopId.equals(dropoffStopId)) {
            throw new InvalidStopSelectionException("Pickup and dropoff stops must be different.");
        }
        if (requestCount >= requests.length) {
            throw new DataFileException("Request storage is full.");
        }
        String requestId = String.format("TR%03d", nextRequestNumber);
        nextRequestNumber++;
        TripRequest request = new TripRequest(requestId, studentMatric, pickupStopId, dropoffStopId);
        requests[requestCount] = request;
        requestCount++;
        return request;
    }

    /** Used only by FileManager when reloading saved requests (keeps their original ids). */
    public void addLoadedRequest(TripRequest request) {
        if (request == null || requestCount >= requests.length) {
            return;
        }
        requests[requestCount] = request;
        requestCount++;
        // keep the auto-number above any id like TR014
        if (request.getRequestId().length() == 5 && request.getRequestId().startsWith("TR")) {
            int num = Integer.parseInt(request.getRequestId().substring(2));
            if (num >= nextRequestNumber) {
                nextRequestNumber = num + 1;
            }
        }
    }

    // ---------- SEARCH ----------

    public BusStop findStopById(String stopId) {
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopId().equals(stopId)) {
                return stops[i];
            }
        }
        return null;
    }

    public LoopBus findBusById(String busId) {
        for (int i = 0; i < busCount; i++) {
            if (buses[i].getBusId().equals(busId)) {
                return buses[i];
            }
        }
        return null;
    }

    public TripRequest findRequestById(String requestId) {
        for (int i = 0; i < requestCount; i++) {
            if (requests[i].getRequestId().equals(requestId)) {
                return requests[i];
            }
        }
        return null;
    }

    /** Fills the given array with every request still WAITING; returns how many were found. */
    public int getWaitingRequests(TripRequest[] out) {
        int found = 0;
        for (int i = 0; i < requestCount && found < out.length; i++) {
            if (requests[i].getStatus().equals(TripRequest.STATUS_WAITING)) {
                out[found] = requests[i];
                found++;
            }
        }
        return found;
    }

    /** Fills the given array with all buses heading in the given direction; returns how many were found. */
    public int findBusesByDirection(String direction, LoopBus[] out) {
        int found = 0;
        for (int i = 0; i < busCount && found < out.length; i++) {
            if (buses[i].getDirection().equals(direction)) {
                out[found] = buses[i];
                found++;
            }
        }
        return found;
    }

    /** Fills the given array with every request made by one student; returns how many were found. */
    public int getRequestsByStudent(String studentMatric, TripRequest[] out) {
        int found = 0;
        for (int i = 0; i < requestCount && found < out.length; i++) {
            if (requests[i].getStudentMatric().equals(studentMatric)) {
                out[found] = requests[i];
                found++;
            }
        }
        return found;
    }

    /** Counts requests currently in the given status (WAITING / ONBOARD / COMPLETED). */
    public int countRequestsByStatus(String status) {
        int count = 0;
        for (int i = 0; i < requestCount; i++) {
            if (requests[i].getStatus().equals(status)) {
                count++;
            }
        }
        return count;
    }

    /** Returns true if a stop with this exact name already exists (case-insensitive). */
    public boolean stopNameExists(String stopName) {
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopName().equalsIgnoreCase(stopName)) {
                return true;
            }
        }
        return false;
    }

    // ---------- UPDATE ----------

    public void updateStopWaitingCount(String stopId, int newCount) throws InvalidStopSelectionException {
        BusStop stop = findStopById(stopId);
        if (stop == null) {
            throw new InvalidStopSelectionException("Unknown stop: " + stopId);
        }
        stop.setWaitingCount(newCount);
    }

    public void assignBusToRequest(String requestId, String busId)
            throws InvalidStopSelectionException, BusFullException {
        TripRequest request = findRequestById(requestId);
        if (request == null) {
            throw new InvalidStopSelectionException("Unknown request: " + requestId);
        }
        LoopBus bus = findBusById(busId);
        if (bus == null) {
            throw new InvalidStopSelectionException("Unknown bus: " + busId);
        }
        if (!bus.hasSpace()) {
            throw new BusFullException("Bus " + busId + " has no seats left."); // spec: throw when 0 seats left
        }
        request.setAssignedBusId(busId);
        request.setStatus(TripRequest.STATUS_ONBOARD);
        bus.setPassengersOnBoard(bus.getPassengersOnBoard() + 1);
    }

    public void completeRequest(String requestId) throws InvalidStopSelectionException {
        TripRequest request = findRequestById(requestId);
        if (request == null) {
            throw new InvalidStopSelectionException("Unknown request: " + requestId);
        }
        request.setStatus(TripRequest.STATUS_COMPLETED);
        BusStop dropoff = findStopById(request.getDropoffStopId());
        if (dropoff != null) {
            dropoff.setAlightingCount(dropoff.getAlightingCount() + 1);
        }
        LoopBus bus = findBusById(request.getAssignedBusId());
        if (bus != null && bus.getPassengersOnBoard() > 0) {
            bus.setPassengersOnBoard(bus.getPassengersOnBoard() - 1);
        }
    }

    // ---------- COUNTS / GETTERS FOR OTHER MEMBERS ----------

    public BusStop[] getStops() { return stops; }
    public int getStopCount() { return stopCount; }
    public LoopBus[] getBuses() { return buses; }
    public int getBusCount() { return busCount; }
    public TripRequest[] getRequests() { return requests; }
    public int getRequestCount() { return requestCount; }
}
