package smarttransit;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * Loads and saves every .txt data file in the data/ folder (pipe-delimited),
 * appends to ai_log.txt, writes route_report.txt and reads config.txt.
 */
public class FileManager {
    private String dataDir;

    public FileManager(String dataDir) {
        this.dataDir = dataDir;
        new File(dataDir).mkdirs();
    }

    private File file(String name) {
        return new File(dataDir, name);
    }

    // =====================================================================
    // Loading (dependency order: stops, roads, users, buses, bookings, stats)
    // =====================================================================

    public void loadAll(TransitSystem system) {
        int warnings = 0;
        warnings += loadFile(system, "stops.txt", 4);
        warnings += loadFile(system, "roads.txt", 3);
        warnings += loadFile(system, "routes.txt", 3);
        warnings += loadFile(system, "users.txt", 5);
        warnings += loadFile(system, "buses.txt", 7);
        warnings += loadFile(system, "bookings.txt", 9);
        loadStats(system);
        system.recalculateReservations();
        System.out.println("Loaded " + system.getStopCount() + " stops, " + system.getRouteCount() + " routes, "
                + system.getUserCount() + " users, "
                + system.getBusCount() + " buses, " + system.getBookingCount() + " bookings"
                + (warnings > 0 ? " (" + warnings + " bad line(s) skipped)" : "") + ".");
    }

    /** Reads one file line by line. A bad line is skipped with a warning. Returns the number of bad lines. */
    private int loadFile(TransitSystem system, String name, int fields) {
        File f = file(name);
        if (!f.exists()) {
            System.out.println("Warning: " + f.getPath() + " not found.");
            return 0;
        }
        int bad = 0;
        int lineNo = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                try {
                    parseCheckedLine(system, name, line, lineNo, fields);
                } catch (DataFileException e) {
                    System.out.println("Warning: skipped " + e.getMessage());
                    bad++;
                }
            }
        } catch (IOException e) {
            System.out.println("Warning: could not read " + name + ": " + e.getMessage());
        }
        return bad;
    }

    /** Splits and parses one line; every problem becomes a DataFileException naming the file and line. */
    private void parseCheckedLine(TransitSystem system, String name, String line, int lineNo, int fields)
            throws DataFileException {
        String[] p = line.split("\\|", -1);
        if (p.length < fields) throw new DataFileException(name, lineNo, "expected " + fields + " fields, found " + p.length);
        try {
            parseLine(system, name, p);
        } catch (InvalidInputException e) {
            throw new DataFileException(name, lineNo, e.getMessage());
        } catch (NumberFormatException e) {
            throw new DataFileException(name, lineNo, "bad number (" + e.getMessage() + ")");
        }
    }

    private void parseLine(TransitSystem system, String name, String[] p) throws InvalidInputException {
        if (name.equals("stops.txt")) {
            system.addStop(new BusStop(p[0].trim(), p[1].trim(), Double.parseDouble(p[2].trim()), Double.parseDouble(p[3].trim())));
        } else if (name.equals("roads.txt")) {
            system.addRoad(p[0].trim(), p[1].trim(), Double.parseDouble(p[2].trim()));
        } else if (name.equals("routes.txt")) {
            system.addShuttleRoute(ShuttleRoute.fromFileString(p));
        } else if (name.equals("users.txt")) {
            String role = p[0].trim();
            if (role.equals("PASSENGER")) {
                StudentUser passenger = new StudentUser(p[1], p[2], p[3], p[4]);
                if (p.length > 5) passenger.setRecoveryHash(p[5]);   // recovery code hash (field added in 2.9)
                system.addUser(passenger);
            }
            else if (role.equals("DRIVER")) system.addUser(new DriverUser(p[1], p[2], p[3], p[4]));
            else if (role.equals("ADMIN")) System.out.println("Note: admin account " + p[1] + " skipped (drivers run the fleet now).");
            else throw new InvalidInputException("unknown role " + role);
        } else if (name.equals("buses.txt")) {
            String status = p[4].trim();
            if (!status.equals(LoopBus.ACTIVE) && !status.equals(LoopBus.OUT_OF_SERVICE))
                throw new InvalidInputException("unknown status " + status);
            String type = p.length > 7 ? p[7].trim() : StandardLoopBus.TYPE;   // bus type added in 4.0
            system.addBus(LoopBus.create(type, p[0].trim(), p[1].trim(), Integer.parseInt(p[2].trim()),
                    Integer.parseInt(p[3].trim()), status, p[5].trim(), p[6].trim()));
        } else if (name.equals("bookings.txt")) {
            String status = p[5].trim();
            if (!status.equals(Booking.CONFIRMED) && !status.equals(Booking.BOARDED) && !status.equals(Booking.WAITING)
                    && !status.equals(Booking.COMPLETED) && !status.equals(Booking.CANCELLED) && !status.equals(Booking.NO_SHOW))
                throw new InvalidInputException("unknown status " + status);
            Booking bk = new Booking(p[0].trim(), p[1].trim(), p[2].trim(), p[3].trim(), p[4].trim(), status,
                    Integer.parseInt(p[6].trim()), p[7].trim(), p[8].trim());
            if (p.length > 9) bk.setNextLeg(p[9].trim()); // connecting trip (field added in 2.3)
            if (p.length > 10 && !p[10].trim().isEmpty()) bk.setBeBy(Long.parseLong(p[10].trim()));   // promised time (6.6)
            system.addBooking(bk);
        }
    }

    /** stats.txt keys for passenger time, in the order of TransitSystem.getTimeStats(). */
    private static final String[] TIME_KEYS = { "WAIT_TOTAL", "WAIT_COUNT", "RIDE_TOTAL", "FIXED_RIDE_TOTAL", "RIDE_COUNT" };

    private static int timeKey(String key) {
        for (int i = 0; i < TIME_KEYS.length; i++) if (TIME_KEYS[i].equals(key)) return i;
        return -1;
    }

    private void loadStats(TransitSystem system) {
        int skipped = 0;
        int trips = 0;
        boolean demo = true;
        boolean simulation = false;
        boolean shortcuts = true;
        double kmSaved = 0;
        double[] time = new double[5];   // WAIT_TOTAL, WAIT_COUNT, RIDE_TOTAL, FIXED_RIDE_TOTAL, RIDE_COUNT
        File f = file("stats.txt");
        if (f.exists()) {
            try (BufferedReader in = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = in.readLine()) != null) {
                    int eq = line.indexOf('=');
                    if (eq < 0) continue;
                    String key = line.substring(0, eq).trim();
                    try {
                        String text = line.substring(eq + 1).trim();
                        if (key.equals("KM_SAVED")) { kmSaved = Double.parseDouble(text); continue; }
                        int t = timeKey(key);
                        if (t >= 0) { time[t] = Double.parseDouble(text); continue; }
                        int value = Integer.parseInt(line.substring(eq + 1).trim());
                        if (key.equals("STOPS_SKIPPED")) skipped = value;
                        if (key.equals("TRIPS_COMPLETED")) trips = value;
                        if (key.equals("DEMO_MODE")) demo = value == 1;
                        if (key.equals("SIMULATION")) simulation = value == 1;
                        if (key.equals("SHORTCUTS")) shortcuts = value == 1;
                    } catch (NumberFormatException e) {
                        System.out.println("Warning: stats.txt bad value for " + key);
                    }
                }
            } catch (IOException e) {
                System.out.println("Warning: could not read stats.txt");
            }
        }
        system.setStats(skipped, trips);
        system.setDemoModeQuietly(demo);
        system.setSimulationQuietly(simulation);
        system.setShortcutQuietly(shortcuts);
        system.setKmSaved(kmSaved);
        system.setTimeStats(time[0], (int) time[1], time[2], time[3], (int) time[4]);
    }

    // =====================================================================
    // Saving: every file is rewritten after each change
    // =====================================================================

    public synchronized void saveAll(TransitSystem system) {
        try {
            try (PrintWriter out = new PrintWriter(new FileWriter(file("stops.txt")))) {
                for (int i = 0; i < system.getStopCount(); i++) out.println(system.getStop(i).toFileString());
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("roads.txt")))) {
                for (int i = 0; i < system.getStopCount(); i++) {
                    for (int j = i + 1; j < system.getStopCount(); j++) {
                        double km = system.getDistance(i, j);
                        if (km > 0) out.println(system.getStop(i).getStopId() + "|" + system.getStop(j).getStopId() + "|" + km);
                    }
                }
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("routes.txt")))) {
                for (int i = 0; i < system.getRouteCount(); i++) out.println(system.getShuttleRoute(i).toFileString());
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("users.txt")))) {
                for (int i = 0; i < system.getUserCount(); i++) out.println(system.getUser(i).toFileString());
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("buses.txt")))) {
                for (int i = 0; i < system.getBusCount(); i++) out.println(system.getBus(i).toFileString());
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("bookings.txt")))) {
                for (int i = 0; i < system.getBookingCount(); i++) out.println(system.getBooking(i).toFileString());
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file("stats.txt")))) {
                out.println("STOPS_SKIPPED=" + system.getStopsSkipped());
                out.println("TRIPS_COMPLETED=" + system.getTripsCompleted());
                out.println("DEMO_MODE=" + (system.isDemoMode() ? 1 : 0));
                out.println("SIMULATION=" + (system.isSimulationMode() ? 1 : 0));
                out.println("SHORTCUTS=" + (system.isShortcutMode() ? 1 : 0));
                out.println("KM_SAVED=" + Math.round(system.getKmSaved() * 100) / 100.0);
                double[] time = system.getTimeStats();
                for (int i = 0; i < TIME_KEYS.length; i++) out.println(TIME_KEYS[i] + "=" + Math.round(time[i] * 100) / 100.0);
            }
        } catch (IOException e) {
            System.out.println("Error: could not save data: " + e.getMessage());
        }
    }

    /** Reads all non-empty lines of a data file into an array (empty array if the file is missing). */
    public synchronized String[] readLines(String name) {
        String[] lines = new String[16];
        int n = 0;
        File f = file(name);
        if (!f.exists()) return new String[0];
        try (BufferedReader in = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                if (n == lines.length) {
                    String[] bigger = new String[lines.length * 2];
                    for (int i = 0; i < n; i++) bigger[i] = lines[i];
                    lines = bigger;
                }
                lines[n++] = line.trim();
            }
        } catch (IOException e) {
            System.out.println("Warning: could not read " + name);
        }
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = lines[i];
        return result;
    }

    /** Rewrites a data file with the first `count` lines of an array. */
    public synchronized void writeLines(String name, String[] lines, int count) {
        try (PrintWriter out = new PrintWriter(new FileWriter(file(name)))) {
            for (int i = 0; i < count; i++) out.println(lines[i]);
        } catch (IOException e) {
            System.out.println("Error: could not write " + name + ": " + e.getMessage());
        }
    }

    /** Appends one AI exchange to ai_log.txt without overwriting earlier entries. */
    public synchronized void appendAiLog(String feature, String userId, String prompt, String reply) {
        try (PrintWriter out = new PrintWriter(new FileWriter(file("ai_log.txt"), true))) {
            out.println("[" + TransitSystem.now() + "] " + feature + " user=" + userId);
            out.println("PROMPT: " + prompt.replace("\n", " / "));
            out.println("REPLY: " + reply.replace("\n", " / "));
            out.println();
        } catch (IOException e) {
            System.out.println("Error: could not write ai_log.txt: " + e.getMessage());
        }
    }

    /** Saves the route efficiency report. Returns the file path. */
    public synchronized String writeReport(String report) throws IOException {
        File f = file("route_report.txt");
        try (PrintWriter out = new PrintWriter(new FileWriter(f))) {
            out.print(report);
        }
        return f.getPath();
    }

    // =====================================================================
    // config.txt (KEY=value, kept out of Git)
    // =====================================================================

    /** Reads one KEY=value setting from config.txt, or returns the default. */
    public static String readConfig(String key, String defaultValue) {
        // On a cloud host there is no config.txt: settings such as API_KEY come from environment variables.
        String env = System.getenv(key);
        if (env != null && !env.trim().isEmpty()) defaultValue = env.trim();
        File f = new File("config.txt");
        if (!f.exists()) return defaultValue;
        try (BufferedReader in = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq > 0 && line.substring(0, eq).trim().equals(key)) {
                    String value = line.substring(eq + 1).trim();
                    return value.isEmpty() ? defaultValue : value;
                }
            }
        } catch (IOException e) {
            // fall through to default
        }
        return defaultValue;
    }
}
