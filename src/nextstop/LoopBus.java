package nextstop;

/** One loop bus running the campus circuit. (Member 2 can extend this.) */
public class LoopBus {
    public static final String DIR_CLOCKWISE = "CLOCKWISE";
    public static final String DIR_COUNTER = "COUNTER-CLOCKWISE";

    private String busId;
    private String plateNumber;
    private int capacity;
    private int passengersOnBoard;
    private String direction;
    private String currentStopId;

    public LoopBus(String busId, String plateNumber, int capacity, String direction, String currentStopId) {
        if (busId == null || busId.trim().isEmpty()) {
            throw new IllegalArgumentException("Bus id cannot be blank.");
        }
        if (plateNumber == null || plateNumber.trim().isEmpty()) {
            throw new IllegalArgumentException("Plate number cannot be blank.");
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be greater than zero.");
        }
        if (!DIR_CLOCKWISE.equals(direction) && !DIR_COUNTER.equals(direction)) {
            throw new IllegalArgumentException("Direction must be CLOCKWISE or COUNTER-CLOCKWISE.");
        }
        this.busId = busId;
        this.plateNumber = plateNumber;
        this.capacity = capacity;
        this.passengersOnBoard = 0;
        this.direction = direction;
        this.currentStopId = currentStopId;
    }

    /** busId|plateNumber|capacity|passengersOnBoard|direction|currentStopId */
    public static LoopBus fromFileString(String line) {
        String[] parts = line.split("\\|");
        LoopBus bus = new LoopBus(parts[0], parts[1], Integer.parseInt(parts[2]), parts[4], parts[5]);
        bus.passengersOnBoard = Integer.parseInt(parts[3]);
        return bus;
    }

    public boolean hasSpace() {
        return passengersOnBoard < capacity;
    }

    public String getBusId() { return busId; }
    public String getPlateNumber() { return plateNumber; }
    public int getCapacity() { return capacity; }

    public int getPassengersOnBoard() { return passengersOnBoard; }
    public void setPassengersOnBoard(int passengersOnBoard) {
        if (passengersOnBoard < 0 || passengersOnBoard > capacity) {
            throw new IllegalArgumentException("Passengers must be between 0 and capacity (" + capacity + ").");
        }
        this.passengersOnBoard = passengersOnBoard;
    }

    public String getDirection() { return direction; }
    public String getCurrentStopId() { return currentStopId; }
    public void setCurrentStopId(String currentStopId) { this.currentStopId = currentStopId; }

    public String toFileString() {
        return busId + "|" + plateNumber + "|" + capacity + "|" + passengersOnBoard
                + "|" + direction + "|" + currentStopId;
    }

    @Override
    public String toString() {
        return busId + " (" + plateNumber + ") " + direction + " at " + currentStopId
                + " [" + passengersOnBoard + "/" + capacity + "]";
    }
}
