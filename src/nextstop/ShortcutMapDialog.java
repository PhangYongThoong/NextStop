package nextstop;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.FlowLayout;
import java.awt.RenderingHints;

/**
 * Member 2 - ShortcutMapDialog.java
 *
 * A Google-Maps-style popup for the DRIVER: it draws the campus road network
 * (from data/roads.txt) using each stop's real GPS coordinates, then
 * highlights the SHORTEST route (Dijkstra, from RoadNetwork) in green from
 * the bus's current stop straight to the next stop that needs service -
 * exactly like a navigation app showing the fastest way around traffic.
 *
 * Member 4's GUI calls:
 *
 *   boolean taken = ShortcutMapDialog.show(frame, bus, engine, network, stops, stopCount);
 *
 * The dialog is modal and returns the driver's choice. If there is nothing
 * to shortcut (next stop needs service), nothing pops up and it returns
 * false. Pure Swing + plain arrays, no Java Collections.
 */
public class ShortcutMapDialog extends JDialog {

    private boolean taken = false;

    private ShortcutMapDialog(JFrame parent, LoopBus bus, String[] routeIds,
                              double routeKm, double loopKm, RoadNetwork net,
                              BusStop[] stops, int stopCount, boolean counterClockwise) {
        super(parent, "NextStop - Shortcut Navigation", true); // modal

        String busName = bus.getBusId() + " (" + bus.getPlateNumber() + ")";
        String targetName = stopName(routeIds[routeIds.length - 1], stops, stopCount);
        JLabel head = new JLabel("  " + busName + "  ->  " + targetName
            + "   |   shortest road " + round1(routeKm) + " km"
            + "   vs   on-route " + round1(loopKm) + " km"
            + "   |   saves " + round1(loopKm - routeKm) + " km");
        head.setFont(head.getFont().deriveFont(Font.BOLD, 13f));

        MapCanvas canvas = new MapCanvas(net, stops, stopCount, routeIds,
                                         counterClockwise, bus.getCurrentStopId());
        canvas.setPreferredSize(new Dimension(760, 560));
        canvas.setBackground(new Color(233, 236, 239)); // map-paper grey

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 20, 8));
        JButton yes = new JButton("Take shortcut (shortest road)");
        JButton no = new JButton("Stay on the loop route");
        yes.addActionListener(e -> { taken = true; dispose(); });
        no.addActionListener(e -> { taken = false; dispose(); });
        buttons.add(yes);
        buttons.add(no);

        setLayout(new BorderLayout());
        add(head, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(parent);
    }

    private static String stopName(String id, BusStop[] stops, int stopCount) {
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopId().equals(id)) return stops[i].getStopName();
        }
        return id;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    /**
     * The map canvas: projects lat/lon to pixels (equirectangular projection,
     * longitude stretched by cos(latitude), north up) and paints every road,
     * every stop, the highlighted shortcut route, the bus and the destination.
     */
    private static class MapCanvas extends JComponent {
        private final RoadNetwork net;
        private final BusStop[] stops;
        private final int stopCount;
        private final String[] routeIds;
        private final boolean counterClockwise;
        private final String busStopId;

        // Projection state, filled in paintComponent before drawing.
        private double pxPerDegLon, pxPerDegLat;
        private double midLat, midLon;
        private int originX, originY;

        MapCanvas(RoadNetwork net, BusStop[] stops, int stopCount, String[] routeIds,
                  boolean counterClockwise, String busStopId) {
            this.net = net;
            this.stops = stops;
            this.stopCount = stopCount;
            this.routeIds = routeIds;
            this.counterClockwise = counterClockwise;
            this.busStopId = busStopId;
        }

        /** Project a lat/lon to canvas pixels (north up). */
        private int xOf(double lon) {
            return originX + (int) Math.round((lon - midLon) * pxPerDegLon * Math.cos(Math.toRadians(midLat)));
        }

        private int yOf(double lat) {
            return originY - (int) Math.round((lat - midLat) * pxPerDegLat);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // ---- 1. Lat/lon bounding box over all stops with coordinates ----
            double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
            double minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
            for (int i = 0; i < stopCount; i++) {
                double la = net.getLat(stops[i].getStopId());
                double lo = net.getLon(stops[i].getStopId());
                if (Double.isNaN(la)) continue;
                if (la < minLat) minLat = la;
                if (la > maxLat) maxLat = la;
                if (lo < minLon) minLon = lo;
                if (lo > maxLon) maxLon = lo;
            }
            if (minLat > maxLat) {
                g2.drawString("No stop coordinates loaded - cannot draw the map.", 20, 30);
                return;
            }
            double padLat = (maxLat - minLat) * 0.12 + 1e-6;
            double padLon = (maxLon - minLon) * 0.12 + 1e-6;
            minLat -= padLat; maxLat += padLat;
            minLon -= padLon; maxLon += padLon;

            // ---- 2. Fit the projection into the canvas (keep aspect ratio) ----
            int w = getWidth(), h = getHeight();
            double pxPerLonFit = w / (maxLon - minLon);
            double pxPerLatFit = h / (maxLat - minLat);
            pxPerDegLon = Math.min(pxPerLonFit, pxPerLatFit);
            pxPerDegLat = pxPerDegLon;
            midLat = (minLat + maxLat) / 2;
            midLon = (minLon + maxLon) / 2;
            originX = w / 2;
            originY = h / 2;

            // ---- 3. Draw every road in the network (light grey) ----
            g2.setStroke(new BasicStroke(2f));
            g2.setColor(new Color(190, 194, 199));
            int n = net.getNodeCount();
            for (int a = 0; a < n; a++) {
                for (int b = a + 1; b < n; b++) {
                    if (net.getRoadKm(a, b) <= 0) continue;
                    double la1 = net.getLat(net.getNodeId(a));
                    double lo1 = net.getLon(net.getNodeId(a));
                    double la2 = net.getLat(net.getNodeId(b));
                    double lo2 = net.getLon(net.getNodeId(b));
                    if (Double.isNaN(la1) || Double.isNaN(la2)) continue;
                    g2.drawLine(xOf(lo1), yOf(la1), xOf(lo2), yOf(la2));
                }
            }

            // ---- 4. Highlight the shortest route (Dijkstra) in green ----
            g2.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(0, 150, 90));
            int[] rx = new int[routeIds.length];
            int[] ry = new int[routeIds.length];
            int rn = 0;
            for (int i = 0; i < routeIds.length; i++) {
                double la = net.getLat(routeIds[i]);
                double lo = net.getLon(routeIds[i]);
                if (Double.isNaN(la)) continue;
                rx[rn] = xOf(lo);
                ry[rn] = yOf(la);
                rn++;
            }
            for (int i = 0; i + 1 < rn; i++) {
                g2.drawLine(rx[i], ry[i], rx[i + 1], ry[i + 1]);
            }

            // ---- 5. Draw all stops as small dots ----
            g2.setFont(g2.getFont().deriveFont(10f));
            for (int i = 0; i < stopCount; i++) {
                double la = net.getLat(stops[i].getStopId());
                double lo = net.getLon(stops[i].getStopId());
                if (Double.isNaN(la)) continue;
                g2.setColor(new Color(90, 90, 90));
                g2.fillOval(xOf(lo) - 3, yOf(la) - 3, 6, 6);
            }

            // ---- 6. Bus marker (blue) and destination (green, labelled) ----
            double busLa = net.getLat(busStopId);
            double busLo = net.getLon(busStopId);
            if (!Double.isNaN(busLa)) {
                g2.setColor(new Color(37, 99, 235));
                g2.fillOval(xOf(busLo) - 8, yOf(busLa) - 8, 16, 16);
                g2.setColor(Color.WHITE);
                g2.fillOval(xOf(busLo) - 3, yOf(busLa) - 3, 6, 6);
            }
            String destId = routeIds[routeIds.length - 1];
            double destLa = net.getLat(destId);
            double destLo = net.getLon(destId);
            if (!Double.isNaN(destLa)) {
                g2.setColor(new Color(0, 150, 90));
                g2.fillOval(xOf(destLo) - 9, yOf(destLa) - 9, 18, 18);
                g2.setColor(Color.WHITE);
                g2.drawString("GO", xOf(destLo) - 8, yOf(destLa) + 4);
            }

            // ---- 7. Direction hint ----
            g2.setColor(new Color(90, 90, 90));
            g2.drawString("N ^", 10, 18);
        }
    }

    /**
     * Package-agnostic entry point for GUIs that use different LoopBus /
     * BusStop classes (e.g. smarttransit's DriverPanel via ShortcutMapBridge).
     * Everything arrives as plain arrays; behaviour is identical to show().
     *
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
    /**
     * Draws a shortcut that the caller has ALREADY decided (e.g. smarttransit's
     * TransitSystem.shortcutOffer), instead of working one out again here.
     * The popup always appears, and the driver's button choice is returned.
     *
     * @param routeIds  the stops of the shortcut, from the bus's stop to the target stop
     * @param shortKm   length of the shortcut
     * @param loopKm    length of the same trip on the loop route
     */
    public static boolean showRoute(JFrame parent, String busId, String plateNumber,
                                    String busStopId, String direction,
                                    String[] routeIds, double shortKm, double loopKm,
                                    String[] stopIds, String[] stopNames,
                                    String[] roads, int roadCount,
                                    double[] lats, double[] lons, int stopCount) {
        if (routeIds == null || routeIds.length < 2) return false;
        RoadNetwork net = new RoadNetwork();
        try {
            net.loadRoadsFromArray(roads, roadCount);
        } catch (Exception e) {
            return false;
        }
        for (int i = 0; i < stopCount; i++) {
            net.addStopCoordinate(stopIds[i], lats[i], lons[i]);
        }
        BusStop[] stops = new BusStop[stopCount];
        for (int i = 0; i < stopCount; i++) {
            stops[i] = new BusStop(stopIds[i], stopNames[i], 1.0);
        }
        LoopBus bus = new LoopBus(busId, plateNumber, 40, direction, busStopId);
        ShortcutMapDialog dlg = new ShortcutMapDialog(parent, bus, routeIds, shortKm, loopKm, net,
                                                      stops, stopCount, LoopBus.DIR_COUNTER.equals(direction));
        dlg.setVisible(true); // modal: blocks until the driver answers
        return dlg.taken;
    }

    public static boolean show(JFrame parent, LoopBus bus, NextStopEngine engine,
                               RoadNetwork network, BusStop[] stops, int stopCount) {
        if (bus == null || engine == null || network == null || !network.hasCoordinates()) {
            return false;
        }
        int idx = engine.indexOfStop(bus.getCurrentStopId(), stops, stopCount);
        if (idx < 0) {
            return false;
        }
        boolean counter = LoopBus.DIR_COUNTER.equals(bus.getDirection());

        // Walk the loop past consecutive empty stops to find the first stop
        // that needs service (the same rule as the engine's advisory).
        int skipped = 0;
        String targetId = null;
        int walk = idx;
        for (int step = 0; step < stopCount; step++) {
            walk = counter ? (walk - 1 + stopCount) % stopCount : (walk + 1) % stopCount;
            BusStop st = stops[walk];
            boolean empty = st.getWaitingCount() == 0 && st.getAlightingCount() == 0;
            if (!empty) {
                targetId = st.getStopId();
                break;
            }
            skipped++;
        }
        if (targetId == null || skipped == 0) {
            return false; // next stop already needs service: stay on route
        }

        // Compare: shortest road (Dijkstra) vs staying on the loop.
        double[] outKm = new double[1];
        String[] routeIds = network.shortestPath(bus.getCurrentStopId(), targetId, outKm);
        if (routeIds == null || routeIds.length < 2) {
            return false; // not connected: cannot advise
        }
        double loopKm = network.loopDistance(bus.getCurrentStopId(), targetId,
                                             stops, stopCount, counter);
        if (loopKm < 0 || outKm[0] >= loopKm) {
            return false; // shortcut saves nothing: no popup
        }

        ShortcutMapDialog dlg = new ShortcutMapDialog(parent, bus, routeIds,
                                                      outKm[0], loopKm, network,
                                                      stops, stopCount, counter);
        dlg.setVisible(true); // modal: blocks until the driver answers
        return dlg.taken;
    }
}
