package nextstop;

/**
 * Member 2 - NextStopEngine.java
 *
 * The routing / decision engine of NextStop. Provides the core services
 * Member 4's GUI (or NextStopApp) can call:
 *
 *   1. calculateEta(...)        - minutes until a bus arrives at a target stop,
 *                                 travelling in its own direction around the loop.
 *   2. validateTrip(...)        - throws InvalidStopSelectionException on bad
 *                                 pick-up / drop-off selections.
 *   3. findFastestBus(...)      - first-come, first-served: the incoming bus
 *                                 with the smallest ETA that still has seats.
 *   4. compareNearbyStops(...)  - "Compare Nearby Stops" tool: weighs walking
 *                                 time + bus ETA + free seats for two candidate
 *                                 stops and recommends the better one.
 *   5. buildDriverStopQueue(...)- the driver's ordered upcoming-stop queue with
 *                                 STOP / SKIP directives and time-saved advisories.
 *
 * ALL data lives in plain arrays passed in from DataStorageManager
 * (BusStop[] + int count, LoopBus[] + int count). No Java Collections.
 */
public class NextStopEngine {

    // Default operating speed used for all segment times (km/h), matching the
    // campus-loop assumption. Change once if a per-bus speed is needed later.
    public static final double BUS_SPEED_KMH = 25.0;

    // Default walking speed for nearby-stop comparison: 80 metres per minute.
    public static final double WALK_KM_PER_MIN = 80.0 / 1000.0;

    // Result of findFastestBus: index into the buses array (-1 = none).
    private int bestBusIndex;
    private double bestBusEtaMinutes;

    public NextStopEngine() {
        bestBusIndex = -1;
        bestBusEtaMinutes = -1.0;
    }

    // =====================================================================
    // 0. SMALL HELPERS
    // =====================================================================

    /** Finds the array index of a stop by its stopId, or -1 if unknown. */
    public int indexOfStop(String stopId, BusStop[] stops, int stopCount) {
        if (stopId == null || stops == null) {
            return -1;
        }
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopId().equals(stopId)) {
                return i;
            }
        }
        return -1;
    }

    /** True when the bus runs counter-clockwise around the loop. */
    private boolean isCounterClockwise(LoopBus bus) {
        return LoopBus.DIR_COUNTER.equals(bus.getDirection());
    }

    /** One step forward in the bus's direction (wraps around the loop). */
    private int stepForward(int idx, boolean counter, int stopCount) {
        if (counter) {
            return (idx - 1 + stopCount) % stopCount;
        }
        return (idx + 1) % stopCount;
    }

    /** Minutes to travel the given distance at the engine's bus speed. */
    private double segmentMinutes(double distanceKm) {
        if (distanceKm <= 0) {
            return 0.0;
        }
        return (distanceKm / BUS_SPEED_KMH) * 60.0;
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    // =====================================================================
    // 1. ETA CALCULATION
    // =====================================================================

    /**
     * Estimated minutes until the given bus arrives at targetStopIndex,
     * travelling in its own direction around the loop.
     *
     * Walks forward from the bus's current stop, adding the segment distance
     * of every stop passed, converting distance to minutes at BUS_SPEED_KMH.
     * NOTE: distanceFromPrevKm is stored on the DESTINATION stop of each
     * segment, so the cost of a segment is read from the stop we arrive at.
     */
    public double calculateEta(LoopBus bus, int targetStopIndex, BusStop[] stops, int stopCount) {
        if (bus == null || stops == null || stopCount <= 0) {
            return -1.0;
        }
        if (targetStopIndex < 0 || targetStopIndex >= stopCount) {
            return -1.0;
        }
        int idx = indexOfStop(bus.getCurrentStopId(), stops, stopCount);
        if (idx < 0) {
            return -1.0; // bus is parked at an unknown stop
        }

        double totalMinutes = 0.0;
        boolean counter = isCounterClockwise(bus);
        int steps = 0;

        // Step around the loop in the bus's direction until we reach the target.
        while (idx != targetStopIndex && steps < stopCount) {
            idx = stepForward(idx, counter, stopCount);
            totalMinutes += segmentMinutes(stops[idx].getDistanceFromPrevKm());
            steps++;
        }

        if (idx != targetStopIndex) {
            return -1.0; // target not reachable (should not happen on a loop)
        }
        return totalMinutes;
    }

    // =====================================================================
    // 2. TRIP VALIDATION (throws InvalidStopSelectionException)
    // =====================================================================

    /**
     * Validates a student's trip request before any seat is reserved.
     * Throws InvalidStopSelectionException when the pick-up / drop-off
     * configuration is impossible, so the GUI can show a friendly message
     * instead of crashing.
     */
    public void validateTrip(int pickupStopIndex, int dropoffStopIndex,
                             BusStop[] stops, int stopCount) throws InvalidStopSelectionException {
        if (stops == null || stopCount <= 0) {
            throw new InvalidStopSelectionException(
                "Stop data is not loaded yet. Please reload the system.");
        }
        if (pickupStopIndex < 0 || pickupStopIndex >= stopCount) {
            throw new InvalidStopSelectionException(
                "Invalid pick-up stop: index " + pickupStopIndex
                + " is outside the 0.." + (stopCount - 1) + " campus loop range.");
        }
        if (dropoffStopIndex < 0 || dropoffStopIndex >= stopCount) {
            throw new InvalidStopSelectionException(
                "Invalid drop-off stop: index " + dropoffStopIndex
                + " is outside the 0.." + (stopCount - 1) + " campus loop range.");
        }
        if (pickupStopIndex == dropoffStopIndex) {
            throw new InvalidStopSelectionException(
                "Pick-up and drop-off are the same stop ("
                + stops[pickupStopIndex].getStopName()
                + "). Please choose two different stops.");
        }
    }

    // =====================================================================
    // 3. FIND FASTEST BUS (first-come, first-served seat allocation)
    // =====================================================================

    /**
     * Scans all buses and selects the one with the smallest ETA at the
     * requested pick-up stop that has at least one free seat.
     * Results are stored and readable via getBestBusIndex() / getBestBusEta().
     * Returns the chosen index, or -1 if no bus with seats is incoming.
     */
    public int findFastestBus(LoopBus[] buses, int busCount,
                              int pickupStopIndex, BusStop[] stops, int stopCount) {
        bestBusIndex = -1;
        bestBusEtaMinutes = -1.0;

        if (buses == null || stops == null || busCount <= 0 || stopCount <= 0) {
            return -1;
        }

        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (b == null) {
                continue;
            }
            if (b.getCapacity() - b.getPassengersOnBoard() <= 0) {
                continue; // full buses never get new requests
            }
            double eta = calculateEta(b, pickupStopIndex, stops, stopCount);
            if (eta < 0) {
                continue;
            }
            // Strictly smaller ETA wins -> ties keep the earlier bus (first-come).
            if (bestBusIndex == -1 || eta < bestBusEtaMinutes) {
                bestBusIndex = i;
                bestBusEtaMinutes = eta;
            }
        }
        return bestBusIndex;
    }

    /** Free seats on a bus (capacity minus passengers on board, never below 0). */
    public int freeSeats(LoopBus bus) {
        if (bus == null) {
            return 0;
        }
        int free = bus.getCapacity() - bus.getPassengersOnBoard();
        return free < 0 ? 0 : free;
    }

    public int getBestBusIndex()        { return bestBusIndex; }
    public double getBestBusEta()       { return bestBusEtaMinutes; }

    // =====================================================================
    // 4. COMPARE NEARBY STOPS
    // =====================================================================

    /**
     * The "Compare Nearby Stops" tool from the project plan.
     *
     * A student is between two stops: walkingDistanceA km from stop A and
     * walkingDistanceB km from stop B. For each candidate we compute:
     *    total minutes = walk time + bus ETA (+ 9999 penalty when no bus
     *                    with a free seat is incoming, so a full stop loses).
     * Returns the recommendation string for the GUI, e.g.
     *   "Choose Stop A (UM Central): 9.5 min total (walk 2.5 + bus 7.0), 12 seat(s) expected free."
     */
    public String compareNearbyStops(int stopIndexA, double walkingDistanceAKm,
                                     int stopIndexB, double walkingDistanceBKm,
                                     LoopBus[] buses, int busCount,
                                     BusStop[] stops, int stopCount) {
        if (stops == null || buses == null || stopCount <= 0 || busCount <= 0) {
            return "Cannot compare stops: system data not loaded.";
        }

        double[] cost  = new double[2];
        double[] walk  = new double[2];
        double[] eta   = new double[2];
        int[]    seats = new int[2];
        String[] names = new String[2];
        int[]    idxs  = new int[] { stopIndexA, stopIndexB };
        double[] walks = new double[] { walkingDistanceAKm, walkingDistanceBKm };

        for (int c = 0; c < 2; c++) {
            names[c] = "Stop " + (char) ('A' + c);
            if (idxs[c] < 0 || idxs[c] >= stopCount) {
                cost[c] = Double.MAX_VALUE;
                continue;
            }
            walk[c] = walks[c] / WALK_KM_PER_MIN;

            int bi = findFastestBus(buses, busCount, idxs[c], stops, stopCount);
            if (bi == -1) {
                eta[c] = 9999.0; // no bus with seats is coming
                seats[c] = 0;
            } else {
                eta[c] = getBestBusEta();
                seats[c] = freeSeats(buses[bi]);
            }
            cost[c] = walk[c] + eta[c];
        }

        if (cost[0] == Double.MAX_VALUE && cost[1] == Double.MAX_VALUE) {
            return "Both stops are invalid. Please re-select your nearby stops.";
        }

        int better = (cost[1] < cost[0]) ? 1 : 0;
        return "Choose " + names[better] + " (" + stops[idxs[better]].getStopName() + "): "
             + round1(cost[better]) + " min total (walk " + round1(walk[better])
             + " + bus " + round1(eta[better]) + "), "
             + seats[better] + " seat(s) expected free.";
    }

    // =====================================================================
    // 5. DRIVER STOP QUEUE (STOP / SKIP directives + time saved)
    // =====================================================================

    /**
     * Builds the driver's ordered upcoming-stop queue for the given bus using
     * the demand-responsive rule: SKIP a stop only when it has zero waiting
     * boarders AND zero alighting passengers.
     *
     * decisions[i]   : "STOP" or "SKIP"
     * minutesAway[i] : ETA of the bus to that stop
     * timeSaved[i]   : minutes saved by skipping (0.0 when the directive is STOP)
     *
     * All arrays must have length >= stopCount. Returns how many entries were
     * filled (always stopCount on a valid loop). The queue starts from the stop
     * AFTER the bus's current position and follows the bus's direction once
     * around the loop.
     */
    public int buildDriverStopQueue(LoopBus bus, BusStop[] stops, int stopCount,
                                    String[] decisions, double[] minutesAway, double[] timeSaved) {
        if (bus == null || stops == null || stopCount <= 0
                || decisions == null || minutesAway == null || timeSaved == null) {
            return 0;
        }
        if (decisions.length < stopCount || minutesAway.length < stopCount
                || timeSaved.length < stopCount) {
            return 0;
        }
        int currentIdx = indexOfStop(bus.getCurrentStopId(), stops, stopCount);
        if (currentIdx < 0) {
            return 0;
        }

        boolean counter = isCounterClockwise(bus);
        int idx = currentIdx;
        int filled = 0;
        for (int step = 0; step < stopCount; step++) {
            idx = stepForward(idx, counter, stopCount);
            BusStop st = stops[idx];
            // Demand-responsive skipping: empty stop (no boarders, no alighting) -> SKIP.
            boolean skip = st.getWaitingCount() == 0 && st.getAlightingCount() == 0;
            double eta = calculateEta(bus, idx, stops, stopCount);

            decisions[filled] = skip ? "SKIP" : "STOP";
            minutesAway[filled] = eta;
            // Time saved by bypassing = travel time of the segment into this stop.
            timeSaved[filled] = skip ? segmentMinutes(st.getDistanceFromPrevKm()) : 0.0;
            filled++;
        }
        return filled;
    }

    // =====================================================================
    // 6. SHORTCUT ADVISORY (text advisory for the driver)
    // =====================================================================

    /**
     * Text-based shortcut advisory for teaching the driver, as shown in a
     * dialog by the GUI or printed in the console.
     *
     * Looks ahead from the bus's current position: if the next stop(s) are
     * all empty (zero waiting AND zero alighting) but a later stop needs
     * service, the driver is offered a "shortcut" straight to that required
     * stop, bypassing the empty ones in between.
     *
     * Returns the advisory message (empty string "" when there is nothing to
     * skip, so the GUI can simply not show a dialog).
     */
    public String getShortcutAdvisory(LoopBus bus, BusStop[] stops, int stopCount) {
        if (bus == null || stops == null || stopCount <= 0) {
            return "";
        }
        int idx = indexOfStop(bus.getCurrentStopId(), stops, stopCount);
        if (idx < 0) {
            return "";
        }

        boolean counter = isCounterClockwise(bus);
        int skippedCount = 0;
        double savedMinutes = 0.0;

        // Walk forward past consecutive empty stops.
        for (int step = 0; step < stopCount; step++) {
            idx = stepForward(idx, counter, stopCount);
            BusStop st = stops[idx];
            boolean empty = st.getWaitingCount() == 0 && st.getAlightingCount() == 0;
            if (!empty) {
                // First stop that needs service reached.
                if (skippedCount == 0) {
                    return ""; // next stop already needs service: no shortcut
                }
                return "Shortcut available: skip " + skippedCount
                     + " empty stop(s) ahead and go straight to " + st.getStopName()
                     + ". Nobody is waiting or getting off at the missed stop(s)."
                     + " Time saved: about " + round1(savedMinutes) + " min.";
            }
            skippedCount++;
            savedMinutes += segmentMinutes(st.getDistanceFromPrevKm());
        }
        return ""; // every stop is empty: nothing to serve anywhere
    }
}
