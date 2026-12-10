package smarttransit;

import java.util.Random;

/**
 * Member 3 - OccupancySensorSimulator
 *
 * Simulates the CCTV + passenger-count sensors on each LoopBus.
 * It does NOT use ArrayList/HashMap - it works on the SAME plain arrays
 * that Member 2's NextStopEngine maintains, and it only ever writes back
 * through simple index assignment. Integration contract with the team:
 *
 *   - Call updateOccupancy(busPlate, currentSeatsUsed, totalSeats, upcomingStopIndex,
 *                          stopNames, pendingBoarders) each time the engine advances.
 *   - Read getPredictedSeatsAtArrival(...) for the passenger screen's
 *     "remaining seats when the bus reaches you" number.
 *   - Read isCrowded(...) for the AI Assistant's crowding warnings.
 *
 * The simulation is deterministic-ish: it mixes real current occupancy with
 * small random boarding/alighting steps so demo numbers look alive.
 */
public class OccupancySensorSimulator {

    private Random random;              // used to fake sensor noise for the demo
    private int lastUpdateCount;        // plain int counter instead of a collection size

    // Latest snapshot per bus, stored in PARALLEL ARRAYS + int counters
    // (same pattern as the rest of NextStop - no java.util collections).
    private String[] trackedBusPlates;
    private int[] trackedSeatsUsed;
    private int[] trackedTotalSeats;
    private int trackedCount;

    private static final int MAX_TRACKED_BUSES = 50;
    private static final int MAX_SENSOR_STEP = 4; // max passengers boarding/alighting per simulated stop

    public OccupancySensorSimulator() {
        random = new Random();
        trackedBusPlates = new String[MAX_TRACKED_BUSES];
        trackedSeatsUsed = new int[MAX_TRACKED_BUSES];
        trackedTotalSeats = new int[MAX_TRACKED_BUSES];
        trackedCount = 0;
        lastUpdateCount = 0;
    }

    // ------------------------------------------------------------------
    // Called by NextStopEngine every time a bus advances to a new stop.
    // Simulates what the CCTV "sees": some passengers alight, some board.
    // ------------------------------------------------------------------
    public void updateOccupancy(String busPlate, int currentSeatsUsed, int totalSeats,
                                int upcomingStopIndex, String[] stopNames, int[] pendingBoarders) {
        if (busPlate == null || totalSeats <= 0) {
            return;
        }

        int seatsUsed = currentSeatsUsed;

        // 1. Some onboard passengers alight at the upcoming stop (cannot exceed current load).
        int alighting = random.nextInt(MAX_SENSOR_STEP);
        if (alighting > seatsUsed) {
            alighting = seatsUsed;
        }
        seatsUsed = seatsUsed - alighting;

        // 2. Pending boarders at the stop try to board, limited by free seats
        //    (first-come, first-served, same rule as the engine).
        if (upcomingStopIndex >= 0 && upcomingStopIndex < pendingBoarders.length) {
            int waiting = pendingBoarders[upcomingStopIndex];
            int freeSeats = totalSeats - seatsUsed;
            int boarding = Math.min(waiting, freeSeats);
            if (boarding > MAX_SENSOR_STEP && random.nextBoolean()) {
                boarding = MAX_SENSOR_STEP; // not everyone rushes on every stop - more realistic demo
            }
            seatsUsed = seatsUsed + boarding;
        }

        // 3. Store/refresh the snapshot for this bus plate.
        int slot = findSlot(busPlate);
        if (slot < 0 && trackedCount < MAX_TRACKED_BUSES) {
            slot = trackedCount;
            trackedCount = trackedCount + 1;
            trackedBusPlates[slot] = busPlate;
        }
        if (slot >= 0) {
            trackedBusPlates[slot] = busPlate;
            trackedSeatsUsed[slot] = seatsUsed;
            trackedTotalSeats[slot] = totalSeats;
        }

        lastUpdateCount = lastUpdateCount + 1;
    }

    /**
     * For the passenger screen: predicted seats still free when the bus ARRIVES
     * at the student's chosen stop. The demo value adds a little sensor noise
     * around the last known occupancy, but never exceeds the real seat count.
     */
    public int getPredictedSeatsAtArrival(String busPlate) {
        int slot = findSlot(busPlate);
        if (slot < 0) {
            return -1; // caller decides what to show when we have no data yet
        }
        int free = trackedTotalSeats[slot] - trackedSeatsUsed[slot];
        int noise = random.nextInt(3); // 0..2 extra seats may free up before arrival
        int predicted = free + noise;
        if (predicted > trackedTotalSeats[slot]) {
            predicted = trackedTotalSeats[slot];
        }
        return predicted;
    }

    /**
     * Three-level occupancy status for the website badges and AI prompts.
     * LOW:      less than 40% full
     * MODERATE: 40% up to (but not including) 80% full
     * CROWDED:  80% or more full
     * Returns "UNKNOWN" when we have never seen this bus.
     */
    public String getOccupancyStatus(String busPlate) {
        int slot = findSlot(busPlate);
        if (slot < 0) {
            return "UNKNOWN";
        }
        double filled = (double) trackedSeatsUsed[slot] / (double) trackedTotalSeats[slot];
        if (filled >= 0.8) {
            return "CROWDED";
        } else if (filled >= 0.4) {
            return "MODERATE";
        }
        return "LOW";
    }

    /** Convenience check for the AI Assistant's crowding warning (status CROWDED). */
    public boolean isCrowded(String busPlate) {
        return getOccupancyStatus(busPlate).equals("CROWDED");
    }

    // ------------------------------------------------------------------
    // Prompt formatting: turns live engine data into ONE clear question
    // for AIHelper.ask(). The caller passes in the student's request so the
    // AI gets full context (buses, seats, status, pending boarders).
    // All loops over plain arrays - no Collections.
    // ------------------------------------------------------------------
    public String buildOccupancyPrompt(String studentQuestion, String[] busPlates,
                                       String[] directions, String[] etas,
                                       int[] seatsUsed, int[] totalSeats,
                                       String[] nextStops, int[] pendingBoarders) {
        StringBuilder sb = new StringBuilder();
        sb.append("NextStop live data. Student asks: " + studentQuestion + ". ");
        sb.append("Buses: ");
        for (int i = 0; i < busPlates.length; i = i + 1) {
            if (i > 0) {
                sb.append("; ");
            }
            int used = seatsUsed[i];
            int total = totalSeats[i];
            String status = "UNKNOWN";
            if (total > 0) {
                if (used * 5 >= total * 4) {
                    status = "CROWDED";
                } else if (used * 2 >= total) {
                    status = "MODERATE";
                } else {
                    status = "LOW";
                }
            }
            sb.append(busPlates[i] + " (" + directions[i] + "), ETA " + etas[i]
                    + " min, seats " + used + "/" + total + " [" + status + "]"
                    + ", next stop " + nextStops[i]
                    + ", " + pendingBoarders[i] + " waiting there");
        }
        sb.append(". Recommend the best bus and boarding stop in 2 short sentences.");
        return sb.toString();
    }

    /** Human-readable status for the driver screen, e.g. "12/40 seats used (CROWDED)". */
    public String getStatusText(String busPlate) {
        int slot = findSlot(busPlate);
        if (slot < 0) {
            return "no sensor data yet";
        }
        String tag = "";
        String status = getOccupancyStatus(busPlate);
        if (!status.equals("LOW")) {
            tag = " - " + status;
        }
        return trackedSeatsUsed[slot] + "/" + trackedTotalSeats[slot] + " seats used" + tag;
    }

    /** Current known occupancy (or -1 if we have never seen this bus). */
    public int getCurrentSeatsUsed(String busPlate) {
        int slot = findSlot(busPlate);
        if (slot < 0) {
            return -1;
        }
        return trackedSeatsUsed[slot];
    }

    /** How many sensor snapshots have been processed in this session (demo/debug). */
    public int getLastUpdateCount() {
        return lastUpdateCount;
    }

    // Linear search with a plain for loop - allowed and expected (no HashMap).
    private int findSlot(String busPlate) {
        for (int i = 0; i < trackedCount; i = i + 1) {
            if (trackedBusPlates[i] != null && trackedBusPlates[i].equals(busPlate)) {
                return i;
            }
        }
        return -1;
    }
}
