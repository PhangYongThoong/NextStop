package nextstop;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * Saves and loads the pipe-delimited (.txt) data files in the data/nextstop folder.
 * Files: stops.txt, buses.txt, requests.txt, summary_report.txt
 */
public class FileManager {

    private static final String DATA_FOLDER = "data" + File.separator + "nextstop";

    /** Make sure the data folder exists before writing any file. */
    private void ensureFolder() {
        File folder = new File(DATA_FOLDER);
        if (!folder.exists()) {
            folder.mkdirs();
        }
    }

    // ---------- SAVE (PrintWriter + FileWriter) ----------

    public void saveStops(DataStorageManager storage) throws IOException {
        ensureFolder();
        PrintWriter writer = new PrintWriter(new FileWriter(DATA_FOLDER + File.separator + "stops.txt"));
        BusStop[] stops = storage.getStops();
        for (int i = 0; i < storage.getStopCount(); i++) {
            writer.println(stops[i].toFileString());
        }
        writer.close();
    }

    public void saveBuses(DataStorageManager storage) throws IOException {
        ensureFolder();
        PrintWriter writer = new PrintWriter(new FileWriter(DATA_FOLDER + File.separator + "buses.txt"));
        LoopBus[] buses = storage.getBuses();
        for (int i = 0; i < storage.getBusCount(); i++) {
            writer.println(buses[i].toFileString());
        }
        writer.close();
    }

    public void saveRequests(DataStorageManager storage) throws IOException {
        ensureFolder();
        PrintWriter writer = new PrintWriter(new FileWriter(DATA_FOLDER + File.separator + "requests.txt"));
        TripRequest[] requests = storage.getRequests();
        for (int i = 0; i < storage.getRequestCount(); i++) {
            writer.println(requests[i].toFileString());
        }
        writer.close();
    }

    /** Convenience: save all three files in one call. */
    public void saveAll(DataStorageManager storage) throws IOException {
        saveStops(storage);
        saveBuses(storage);
        saveRequests(storage);
    }

    // ---------- LOAD (BufferedReader) ----------

    public void loadStops(DataStorageManager storage) throws IOException {
        File file = new File(DATA_FOLDER + File.separator + "stops.txt");
        if (!file.exists()) {
            seedDefaultStops(storage);   // first run: create the 22 UM stops
            saveStops(storage);
            return;
        }
        BufferedReader reader = new BufferedReader(new FileReader(file));
        String line = reader.readLine();
        while (line != null) {
            if (!line.trim().isEmpty()) {
                storage.addStop(BusStop.fromFileString(line));
            }
            line = reader.readLine();
        }
        reader.close();
    }

    public void loadBuses(DataStorageManager storage) throws IOException {
        File file = new File(DATA_FOLDER + File.separator + "buses.txt");
        if (!file.exists()) {
            seedDefaultBuses(storage);   // first run: the two 7:30 AM loop buses
            saveBuses(storage);
            return;
        }
        BufferedReader reader = new BufferedReader(new FileReader(file));
        String line = reader.readLine();
        while (line != null) {
            if (!line.trim().isEmpty()) {
                storage.addBus(LoopBus.fromFileString(line));
            }
            line = reader.readLine();
        }
        reader.close();
    }

    public void loadRequests(DataStorageManager storage) throws IOException {
        File file = new File(DATA_FOLDER + File.separator + "requests.txt");
        if (!file.exists()) {
            return; // no saved requests yet, that is fine
        }
        BufferedReader reader = new BufferedReader(new FileReader(file));
        String line = reader.readLine();
        while (line != null) {
            if (!line.trim().isEmpty()) {
                storage.addLoadedRequest(TripRequest.fromFileString(line));
            }
            line = reader.readLine();
        }
        reader.close();
    }

    /** Convenience: load everything on startup. */
    public void loadAll(DataStorageManager storage) throws IOException {
        loadStops(storage);
        loadBuses(storage);
        loadRequests(storage);
    }

    // ---------- SUMMARY REPORT ----------

    public void generateSummaryReport(DataStorageManager storage) throws IOException {
        ensureFolder();
        PrintWriter writer = new PrintWriter(new FileWriter(DATA_FOLDER + File.separator + "summary_report.txt"));

        writer.println("=============================================");
        writer.println("       NEXTSTOP SUMMARY REPORT");
        writer.println("=============================================");

        writer.println();
        writer.println("STOPS (" + storage.getStopCount() + "):");
        BusStop[] stops = storage.getStops();
        for (int i = 0; i < storage.getStopCount(); i++) {
            writer.println("  " + stops[i].toString());
        }

        writer.println();
        writer.println("BUSES (" + storage.getBusCount() + "):");
        LoopBus[] buses = storage.getBuses();
        for (int i = 0; i < storage.getBusCount(); i++) {
            writer.println("  " + buses[i].toString());
        }

        int waiting = 0, onboard = 0, completed = 0;
        TripRequest[] requests = storage.getRequests();
        for (int i = 0; i < storage.getRequestCount(); i++) {
            String s = requests[i].getStatus();
            if (s.equals(TripRequest.STATUS_WAITING)) waiting++;
            else if (s.equals(TripRequest.STATUS_ONBOARD)) onboard++;
            else completed++;
        }
        writer.println();
        writer.println("TRIP REQUESTS (" + storage.getRequestCount() + "):");
        writer.println("  Waiting  : " + waiting);
        writer.println("  Onboard  : " + onboard);
        writer.println("  Completed: " + completed);

        writer.println();
        writer.println("MOST WAITING (top 5):");
        // simple selection-style ranking using parallel index arrays (no Collections)
        int[] waitCounts = new int[storage.getStopCount()];
        for (int i = 0; i < storage.getStopCount(); i++) {
            waitCounts[i] = stops[i].getWaitingCount();
        }
        for (int rank = 0; rank < 5 && rank < storage.getStopCount(); rank++) {
            int best = rank;
            for (int j = rank + 1; j < storage.getStopCount(); j++) {
                if (waitCounts[j] > waitCounts[best]) best = j;
            }
            int tmp = waitCounts[rank]; waitCounts[rank] = waitCounts[best]; waitCounts[best] = tmp;
            writer.println("  " + (rank + 1) + ". " + stops[rank].toString());
        }

        writer.close();
    }

    // ---------- FIRST-RUN SEED DATA ----------

    private void seedDefaultStops(DataStorageManager storage) {
        // The 22 UM loop stops in circuit order. distanceFromPrevKm is the road
        // distance from the PREVIOUS stop to this one (first stop = 0).
        String[][] stopData = {
            {"S01", "UM Central", "0.0"},
            {"S02", "KK3 / KK4 / KK7", "0.6"},
            {"S03", "Academy of Malay Studies (APM)", "0.5"},
            {"S04", "KK8 / KK10", "0.7"},
            {"S05", "Academy of Islamic Studies (API)", "0.8"},
            {"S06", "KK11", "0.5"},
            {"S07", "KK5", "0.6"},
            {"S08", "KK12", "0.4"},
            {"S09", "PASUM", "0.9"},
            {"S10", "KTM Angkasapuri Station", "1.4"},
            {"S11", "Pantai Permai", "1.2"},
            {"S12", "Bangsar South", "1.1"},
            {"S13", "KK1", "0.9"},
            {"S14", "Faculty of Engineering", "0.6"},
            {"S15", "International House", "0.4"},
            {"S16", "Flat SS17", "0.8"},
            {"S17", "SK Sri Damai", "0.7"},
            {"S18", "PJ220 Happy Mansion Apartment", "0.6"},
            {"S19", "PJ220 Happy Mansion Apartment Gate A", "0.2"},
            {"S20", "PJ233 Shell 17/22", "0.5"},
            {"S21", "Perumahan Seksyen 16", "0.8"},
            {"S22", "KK13", "0.7"}
        };
        for (int i = 0; i < stopData.length; i++) {
            storage.addStop(new BusStop(stopData[i][0], stopData[i][1],
                    Double.parseDouble(stopData[i][2])));
        }
    }

    private void seedDefaultBuses(DataStorageManager storage) {
        // Two buses depart UM Central (S01) at 7:30 AM in opposite directions.
        storage.addBus(new LoopBus("BUS01", "WVA1234", 40,
                LoopBus.DIR_CLOCKWISE, "S01"));
        storage.addBus(new LoopBus("BUS02", "WVB5678", 40,
                LoopBus.DIR_COUNTER, "S01"));
    }
}
