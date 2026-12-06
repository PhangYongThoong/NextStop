package smarttransit;

import javax.swing.JFrame;

/**
 * Adapter that connects the smarttransit driver GUI to Member 2's
 * nextstop.ShortcutMapDialog (the Google-Maps-style shortcut popup).
 * The popup draws the shortcut TransitSystem.shortcutOffer() found, so the map
 * always shows the same target stop and road the bus will really drive.
 *
 * smarttransit and nextstop use different LoopBus/BusStop classes, so this
 * bridge copies the needed values into plain arrays and hands them to the
 * nextstop dialog. DriverPanel only needs one line:
 *
 *     boolean taken = ShortcutMapBridge.show(this, bus, system);
 *     system.answerShortcut((DriverUser) user, taken);
 *
 * (When there is no shortcut, show() returns false without opening anything.)
 */
public final class ShortcutMapBridge {

    private ShortcutMapBridge() { } // static-only utility

    /**
     * Shows Member 2's map popup for the given bus when a shortcut exists.
     * Returns true when the driver chose "Take shortcut".
     */
    public static boolean show(JFrame parent, LoopBus bus, TransitSystem system) {
        // The shortcut the program will actually drive (same target stop and road as the bus).
        Route[] offer = system.shortcutOffer(bus);
        if (offer == null) return false;          // no shortcut: nothing to ask
        Route along = offer[0], shortWay = offer[1];
        try {
            int stopCount = system.getStopCount();
            String[] stopIds = new String[stopCount];
            String[] stopNames = new String[stopCount];
            double[] lats = new double[stopCount];
            double[] lons = new double[stopCount];
            for (int i = 0; i < stopCount; i++) {
                BusStop s = system.getStop(i);
                stopIds[i] = s.getStopId();
                stopNames[i] = s.getName();
                lats[i] = s.getLatitude();
                lons[i] = s.getLongitude();
            }

            // the shortcut as stop IDs, in driving order
            String[] routeIds = new String[shortWay.getLength()];
            for (int i = 0; i < shortWay.getLength(); i++) routeIds[i] = stopIds[shortWay.getStopIndex(i)];

            // the road network as "fromId|toId|km" triples (plain arrays)
            String[] roads = new String[stopCount * stopCount + 1];
            int roadCount = 0;
            for (int i = 0; i < stopCount; i++) {
                for (int j = i + 1; j < stopCount; j++) {
                    double km = system.getDistance(i, j);
                    if (km > 0) roads[roadCount++] = stopIds[i] + "|" + stopIds[j] + "|" + km;
                }
            }

            String direction = "B".equals(bus.getRouteCode())
                    ? nextstop.LoopBus.DIR_COUNTER : nextstop.LoopBus.DIR_CLOCKWISE;
            return nextstop.ShortcutMapDialog.showRoute(parent,
                    bus.getBusId(), bus.getPlateNumber(), bus.getCurrentStopId(), direction,
                    routeIds, shortWay.getTotalKm(), along.getTotalKm(),
                    stopIds, stopNames, roads, roadCount, lats, lons, stopCount);
        } catch (Exception e) {
            // the map could not be drawn: fall back to a simple question so the driver still decides
            int answer = javax.swing.JOptionPane.showConfirmDialog(parent, String.format(
                    "Shortcut available: %.1f km by the shortest road instead of %.1f km on the route.%n"
                    + "Nobody is waiting or getting off at the %d stop(s) it misses.%n%nTake the shortcut?",
                    shortWay.getTotalKm(), along.getTotalKm(), along.getStopsPassed()),
                    "Shortcut advisory", javax.swing.JOptionPane.YES_NO_OPTION);
            return answer == javax.swing.JOptionPane.YES_OPTION;
        }
    }
}
