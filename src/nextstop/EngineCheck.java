package nextstop;

import javax.swing.JFrame;

/** Demo: popup shortcut advisory with a schematic route map for the driver. */
/**
 * Demo: Google-Maps-style shortcut popup for the driver.
 * Loads the real road network + coordinates and pops the navigation dialog.
 */
public class EngineCheck {
    public static void main(String[] args) throws Exception {
        DataStorageManager s = new DataStorageManager();
        new FileManager().loadAll(s);
        NextStopEngine e = new NextStopEngine();
        LoopBus bus = s.getBuses()[0];
        BusStop[] stops = s.getStops();

        // Road network from the shared data files.
        RoadNetwork net = new RoadNetwork();
        net.loadRoads("data/roads.txt");
        net.loadCoordinates("data/nextstop/stop_coords.txt");

        System.out.println("Bus: " + bus);
        System.out.println("Road network nodes: " + net.getNodeCount());

        // Give the 3rd upcoming stop some waiting passengers so the advisory fires.
        // Quick Dijkstra sanity check: S01 -> S05.
        double[] km = new double[1];
        String[] p = net.shortestPath("S01", "S05", km);
        System.out.print("Shortest S01->S05 (" + Math.round(km[0] * 100) / 100.0 + " km): ");
        for (int i = 0; i < p.length; i++) System.out.print(p[i] + (i < p.length - 1 ? " -> " : ""));
        System.out.println();

        // Give the 3rd upcoming loop stop waiting passengers so the shortcut fires.
        int i = e.indexOfStop(bus.getCurrentStopId(), stops, s.getStopCount());
        i = (i + 1) % s.getStopCount();
        i = (i + 1) % s.getStopCount();
        i = (i + 1) % s.getStopCount();
        stops[i].setWaitingCount(6);
        System.out.println("Demand injected at " + stops[i].getStopName());

        JFrame frame = new JFrame("NextStop driver demo");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(400, 200);

        System.out.println("Opening shortcut advisory popup...");
        boolean taken = ShortcutAdvisoryDialog.show(frame, bus, e, stops, s.getStopCount());
        System.out.println("Opening shortcut map popup...");
        boolean taken = ShortcutMapDialog.show(frame, bus, e, net, stops, s.getStopCount());
        System.out.println("Driver chose: " + (taken ? "TAKE the shortcut" : "STAY on route"));
        System.exit(0);
    }
}
