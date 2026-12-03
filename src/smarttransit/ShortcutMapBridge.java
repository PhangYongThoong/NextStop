package smarttransit;

import javax.swing.JFrame;

/**
 * Adapter that connects the smarttransit driver GUI to Member 2's
 * nextstop.ShortcutMapDialog (the Google-Maps-style shortcut popup).
 *
 * smarttransit and nextstop use different LoopBus/BusStop classes, so this
 * bridge copies the needed values into plain arrays and hands them to the
 * nextstop dialog. DriverPanel only needs one line:
 *
 *     boolean taken = ShortcutMapBridge.show(this, bus, system);
 *     system.answerShortcut((DriverUser) user, taken);
 *
 * (When the popup is not shown - no shortcut worth taking - show() returns
 * false without blocking, which means "stay on route".)
 */
public final class ShortcutMapBridge {

    private ShortcutMapBridge() { } // static-only utility

    /**
     * Shows Member 2's map popup for the given bus when a shortcut exists.
     * Returns true when the driver chose "Take shortcut".
     */
    public static boolean show(JFrame parent, LoopBus bus, TransitSystem system) {
        try {
            int stopCount = system.getStopCount();
            String[] stopIds = new String[stopCount];
            String[] stopNames = new String[stopCount];
            int[] waiting = new int[stopCount];
            int[] alighting = new int[stopCount];
            double[] lats = new double[stopCount];
            double[] lons = new double[stopCount];

            for (int i = 0; i < stopCount; i++) {
                BusStop s = system.getStop(i);
                stopIds[i] = s.getStopId();
                stopNames[i] = s.getName();
                waiting[i] = system.waitingAt(s.getStopId());
                alighting[i] = 0; // smarttransit tracks drop-offs elsewhere; waiting is the driver-relevant signal
                lats[i] = s.getLatitude();
                lons[i] = s.getLongitude();
            }

            // Collect the road network as "fromId|toId|km" triples (plain arrays).
            String[] roads = new String[stopCount * stopCount + 1];
            int roadCount = 0;
            for (int i = 0; i < stopCount; i++) {
                for (int j = i + 1; j < stopCount; j++) {
                    double km = system.getDistance(i, j);
                    if (km > 0) {
                        roads[roadCount++] = stopIds[i] + "|" + stopIds[j] + "|" + km;
                    }
                }
            }

            // nextstop uses the same CLOCKWISE / COUNTER-CLOCKWISE wording.
            String direction = "B".equals(bus.getRouteCode())
                    ? nextstop.LoopBus.DIR_COUNTER : nextstop.LoopBus.DIR_CLOCKWISE;

            return nextstop.ShortcutMapDialog.showPlain(parent,
                    bus.getBusId(), bus.getPlateNumber(), bus.getCurrentStopId(), direction,
                    stopIds, stopNames, waiting, alighting,
                    roads, roadCount, lats, lons, stopCount);
        } catch (Exception e) {
            // The map popup must never break the driver's workflow.
            return false;
        }
    }
}
