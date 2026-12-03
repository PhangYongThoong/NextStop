package nextstop;

/** Quick self-test for the Member 1 classes. Run: java nextstop.SmokeTest */
public class SmokeTest {
    public static void main(String[] args) {
        try {
            DataStorageManager storage = new DataStorageManager();
            FileManager files = new FileManager();

            files.loadAll(storage); // first run seeds 22 stops + 2 buses

            TripRequest r1 = storage.addRequest("U2100001", "S01", "S09");
            storage.addRequest("U2100002", "S03", "S14");
            storage.assignBusToRequest(r1.getRequestId(), "BUS01");
            try { storage.assignBusToRequest("TR999", "BUS01"); } catch (InvalidStopSelectionException | BusFullException e) { System.out.println("Validation OK: " + e.getMessage()); }
            storage.completeRequest(r1.getRequestId());
            storage.updateStopWaitingCount("S01", 7);

            files.saveAll(storage);
            files.generateSummaryReport(storage);
            System.out.println("First run OK: " + storage.getStopCount() + " stops, "
                    + storage.getBusCount() + " buses, " + storage.getRequestCount() + " requests");

            // ---- validation tests: each bad input must be rejected ----
            try { storage.addRequest("", "S01", "S09"); System.out.println("BUG: blank matric accepted"); }
            catch (Exception e) { System.out.println("Validation OK: " + e.getMessage()); }
            try { storage.addRequest("U2100001", "S01", "S01"); System.out.println("BUG: same stops accepted"); }
            catch (Exception e) { System.out.println("Validation OK: " + e.getMessage()); }
            try { new LoopBus("BUS03", "WXX1111", 40, "SIDEWAYS", "S01"); System.out.println("BUG: bad direction accepted"); }
            catch (Exception e) { System.out.println("Validation OK: " + e.getMessage()); }

            // ---- new search method tests ----
            LoopBus[] clockwise = new LoopBus[storage.getBusCount()];
            System.out.println("Clockwise buses found: "
                    + storage.findBusesByDirection(LoopBus.DIR_CLOCKWISE, clockwise));
            TripRequest[] mine = new TripRequest[storage.getRequestCount()];
            System.out.println("Requests by U2100001: " + storage.getRequestsByStudent("U2100001", mine));
            System.out.println("WAITING count: " + storage.countRequestsByStatus(TripRequest.STATUS_WAITING));
            System.out.println("stopNameExists('UM Central'): " + storage.stopNameExists("um central"));

            // simulate a restart: fresh storage, reload from files
            DataStorageManager reloaded = new DataStorageManager();
            new FileManager().loadAll(reloaded);
            System.out.println("Reload OK : " + reloaded.getStopCount() + " stops, "
                    + reloaded.getBusCount() + " buses, " + reloaded.getRequestCount() + " requests");
            System.out.println("Reloaded request: " + reloaded.findRequestById(r1.getRequestId()));
        } catch (Exception e) {
            System.out.println("FAILED: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
