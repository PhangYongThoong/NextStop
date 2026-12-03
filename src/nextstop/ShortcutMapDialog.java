        }
    }

    /**
     * Shows the Google-Maps-style shortcut popup when a shortcut exists.
     * Package-agnostic entry point for GUIs that use different LoopBus /
     * BusStop classes (e.g. smarttransit's DriverPanel via ShortcutMapBridge).
     * Everything arrives as plain arrays; behaviour is identical to show().
     *
     * A shortcut exists when the bus's next stop(s) on the loop are all empty
     * but a later stop needs service, AND the Dijkstra shortest road to that
     * stop is shorter than staying on the loop.
     *
     * @return true when the driver chose "Take shortcut", false otherwise
     *         (including when no popup appeared because nothing to skip).
     * @param busStopId    where the bus is now
     * @param direction    "CLOCKWISE" or "COUNTER-CLOCKWISE"
     * @param stopIds      parallel arrays describing the loop stops
     * @param stopNames
     * @param waiting      waiting passengers per stop
     * @param alighting    alighting passengers per stop
     * @param roads        "fromId|toId|km" triples
     * @param roadCount    how many entries of roads are valid
     * @param lats, lons   GPS coordinates per stop
     * @param stopCount    number of loop stops
     * @return true when the driver chose "Take shortcut"
     */
    public static boolean showPlain(JFrame parent, String busId, String plateNumber,
                                    String busStopId, String direction,
                                    String[] stopIds, String[] stopNames,
                                    int[] waiting, int[] alighting,
                                    String[] roads, int roadCount,
                                    double[] lats, double[] lons, int stopCount) {
        // Build an in-memory RoadNetwork.
        RoadNetwork net = new RoadNetwork();
        try {
            net.loadRoadsFromArray(roads, roadCount);
        } catch (Exception e) {
            return false;
        }
        for (int i = 0; i < stopCount; i++) {
            net.addStopCoordinate(stopIds[i], lats[i], lons[i]);
        }

        // Light-weight stand-ins exposing what show() needs.
        final nextstop.BusStop[] stops = new nextstop.BusStop[stopCount];
        for (int i = 0; i < stopCount; i++) {
            stops[i] = new nextstop.BusStop(stopIds[i], stopNames[i], 1.0);
            stops[i].setWaitingCount(waiting[i]);
            stops[i].setAlightingCount(alighting[i]);
        }
        final nextstop.LoopBus bus = new nextstop.LoopBus(busId, plateNumber, 40, direction, busStopId);

        // Reuse show() by calling its internals through a tiny engine stub.
        nextstop.NextStopEngine engine = new nextstop.NextStopEngine();
        return show(parent, bus, engine, net, stops, stopCount);
    }
    public static boolean show(JFrame parent, LoopBus bus, NextStopEngine engine,
                               RoadNetwork network, BusStop[] stops, int stopCount) {
        if (bus == null || engine == null || network == null || !network.hasCoordinates()) {
            return false;
