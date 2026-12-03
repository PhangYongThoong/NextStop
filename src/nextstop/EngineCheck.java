package nextstop;

/** Quick check of Member 2's shortcut advisory against the real 22-stop data. */
public class EngineCheck {
    public static void main(String[] args) throws Exception {
        DataStorageManager s = new DataStorageManager();
        new FileManager().loadAll(s);
        NextStopEngine e = new NextStopEngine();
        LoopBus bus = s.getBuses()[0];
        BusStop[] stops = s.getStops();

        System.out.println("stops=" + s.getStopCount() + " buses=" + s.getBusCount());
        System.out.println("Bus: " + bus + "\n");

        // Case 1: no demand at all -> no advisory
        System.out.println("Case 1 (no demand): [" + e.getShortcutAdvisory(bus, stops, s.getStopCount()) + "]");

        // Case 2: next two stops empty, then a busy one -> advisory fires
        // Walk the bus's direction to find the next 2 stops, leave them empty,
        // and give the 3rd stop waiting passengers.
        int i = e.indexOfStop(bus.getCurrentStopId(), stops, s.getStopCount());
        i = (i + 1) % s.getStopCount();
        i = (i + 1) % s.getStopCount();
        i = (i + 1) % s.getStopCount();
        stops[i].setWaitingCount(6);
        System.out.println("Case 2 (2 empty stops then demand at " + stops[i].getStopName() + "):");
        System.out.println("  " + e.getShortcutAdvisory(bus, stops, s.getStopCount()));

        // Case 3: demand at the very next stop -> no advisory
        int j = e.indexOfStop(bus.getCurrentStopId(), stops, s.getStopCount());
        j = (j + 1) % s.getStopCount();
        stops[j].setWaitingCount(4);
        System.out.println("Case 3 (demand at next stop " + stops[j].getStopName() + "):");
        System.out.println("  [" + e.getShortcutAdvisory(bus, stops, s.getStopCount()) + "]");
    }
}
