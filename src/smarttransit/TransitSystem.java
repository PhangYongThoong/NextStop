package smarttransit;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The hub of NextStop. It stores every object in plain arrays with an
 * int counter (no Java Collections), keeps the road network in a 2D distance
 * array and implements all business rules.
 *
 * The Swing GUI, the text menu and the web server (the NextStop website)
 * all call these methods, so the rules are written once. Every public method
 * is synchronized because the web server and the Swing timer can call the
 * system from different threads at the same time.
 */
public class TransitSystem {

    // ---------- constants ----------
    public static final double SPEED_KMH = 20.0;          // average shuttle speed on campus
    public static final double FUEL_PER_SKIP_LITRES = 0.05; // our estimate per skipped stop
    public static final double FUEL_PER_KM_LITRES = 0.3;    // our estimate for a diesel shuttle
    public static final double CO2_PER_LITRE_KG = 2.68;   // diesel
    public static final double GPS_ARRIVE_METRES = 50.0;  // GPS auto-arrival radius
    public static final int MAX_STOPS = 100;
    public static final int MAX_BUSES = 50;

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ---------- data stored in plain arrays ----------
    private CampusUser[] users = new CampusUser[50];
    private int userCount = 0;

    private BusStop[] stops = new BusStop[MAX_STOPS];
    private int stopCount = 0;

    private LoopBus[] buses = new LoopBus[MAX_BUSES];
    private int busCount = 0;

    private Booking[] bookings = new Booking[100];
    private int bookingCount = 0;

    /** distance[i][j] = road length in km between stop i and stop j, 0 = no direct road. */
    private double[][] distance = new double[MAX_STOPS][MAX_STOPS];

    /** The two directions of the NextStop campus loop: A (clockwise) and B (counter-clockwise). */
    private ShuttleRoute[] routes = new ShuttleRoute[20];
    private int routeCount = 0;

    /** Demo mode lets bookings through outside service hours (for testing and the video). */
    private boolean demoMode = true;

    /** Simulation mode: buses drive their routes by themselves and simulated riders book trips. */
    private boolean simulationMode = false;

    /**
     * Shortcut advisories: when the stops before the next required stop are
     * empty and the shortest road (Dijkstra) saves at least 1 km (0.5 km for an express bus),
     * the driver is offered a shortcut. The bus follows its route otherwise.
     */
    private boolean shortcutMode = true;

    /** Optional fake clock for demos: CLOCK=2026-12-04 12:45 in config.txt. */
    private long clockOffsetSeconds = 0;

    // ---------- counters for the report ----------
    private int stopsSkipped = 0;
    private double kmSaved = 0;      // km saved by shortcuts

    // ---------- passenger time (measured on the buses' driving clocks, in minutes) ----------
    /** A fixed 30-minute timetable makes a student who arrives at a random time wait 15 minutes on average. */
    public static final double FIXED_SCHEDULE_WAIT = 15.0;
    private double waitTotal = 0;      // booking -> boarding
    private int waitCount = 0;
    private double rideTotal = 0;      // boarding -> drop-off
    private double fixedRideTotal = 0; // the same rides if the bus had stopped at every stop on its loop
    private int rideCount = 0;
    private int tripsCompleted = 0;
    private int nextBookingNo = 1001;

    // ---------- trip log shown on the driver screens ----------
    private String[] tripLog = new String[200];
    private int logCount = 0;

    private FileManager fileManager; // null = do not save (used in tests)

    public void setFileManager(FileManager fileManager) {
        this.fileManager = fileManager;
    }

    /** Save every data file after a change (business rule 10). */
    private void save() {
        if (fileManager != null) {
            fileManager.saveAll(this);
        }
    }

    public TransitSystem() {
        String fake = FileManager.readConfig("CLOCK", "");
        if (!fake.isEmpty()) {
            try {
                LocalDateTime t = LocalDateTime.parse(fake.trim().replace(' ', 'T'));
                clockOffsetSeconds = java.time.Duration.between(LocalDateTime.now(), t).getSeconds();
                System.out.println("Clock set to " + t + " (CLOCK in config.txt).");
            } catch (Exception e) {
                System.out.println("Warning: CLOCK in config.txt must look like 2026-12-04 12:45");
            }
        }
    }

    /** Current time, moved by the optional CLOCK setting. */
    public LocalDateTime clock() {
        return LocalDateTime.now().plusSeconds(clockOffsetSeconds);
    }

    public static String now() {
        return LocalDateTime.now().format(TIME_FORMAT);
    }

    /** Replace the file delimiter and line breaks so user text cannot break a data line. */
    public static String clean(String text) {
        if (text == null) return "";
        return text.replace("|", "/").replace("\r", " ").replace("\n", " ").trim();
    }

    // =====================================================================
    // Users
    // =====================================================================

    public synchronized void addUser(CampusUser u) throws InvalidInputException {
        if (findUser(u.getUserId()) != null)
            throw new InvalidInputException("User ID " + u.getUserId() + " already exists.");
        if (userCount == users.length) {
            CampusUser[] bigger = new CampusUser[users.length * 2];
            for (int i = 0; i < userCount; i++) bigger[i] = users[i];
            users = bigger;
        }
        users[userCount] = u;
        userCount++;
    }

    public synchronized CampusUser findUser(String userId) {
        if (userId == null) return null;
        for (int i = 0; i < userCount; i++) {
            if (users[i].getUserId().equalsIgnoreCase(userId.trim())) return users[i];
        }
        return null;
    }

    public synchronized int getUserCount() { return userCount; }
    public synchronized CampusUser getUser(int i) { return users[i]; }

    public synchronized CampusUser login(String userId, String password) throws AuthenticationException {
        if (userId == null || userId.trim().isEmpty() || password == null || password.isEmpty())
            throw new AuthenticationException("Please enter your user ID and password.");
        CampusUser u = findUser(userId);
        if (u == null || !u.checkPassword(password))
            throw new AuthenticationException("Wrong user ID or password.");
        if (!u.isPasswordHashed()) {       // old plain-text password: store it hashed from now on
            u.setPlainPassword(password);
            save();
        }
        return u;
    }

    /** Passenger self sign-up. */
    public synchronized StudentUser signUp(String userId, String name, String password, String matricNo)
            throws InvalidInputException {
        userId = clean(userId);
        name = clean(name);
        matricNo = clean(matricNo);
        password = clean(password);
        if (userId.isEmpty() || name.isEmpty() || password.isEmpty() || matricNo.isEmpty())
            throw new InvalidInputException("All fields are required.");
        if (userId.contains(" "))
            throw new InvalidInputException("User ID cannot contain spaces.");
        if (password.length() < 4)
            throw new InvalidInputException("Password must be at least 4 characters.");
        StudentUser p = new StudentUser(userId, name, CampusUser.hashPassword(password), matricNo);
        addUser(p);
        save();
        return p;
    }

    /** Gives a passenger a new recovery code (the old one stops working). Returns the code to show once. */
    public synchronized String createRecoveryCode(StudentUser p) {
        String code = p.newRecoveryCode();
        save();
        return code;
    }

    /**
     * Forgot password: a passenger proves who they are with their recovery code and chooses a new
     * password. The used code is replaced by a new one, which is returned to show once.
     * After 5 wrong codes, resets for that account are blocked for 10 minutes.
     * The error message does not say whether the user ID exists.
     */
    public synchronized String resetPassword(String userId, String code, String newPassword)
            throws AuthenticationException, InvalidInputException {
        newPassword = clean(newPassword);
        if (clean(userId).isEmpty() || clean(code).isEmpty() || newPassword.isEmpty())
            throw new InvalidInputException("Please fill in your user ID, recovery code and a new password.");
        if (newPassword.length() < 4)
            throw new InvalidInputException("The new password must be at least 4 characters.");
        CampusUser u = findUser(userId);
        if (!(u instanceof StudentUser))
            throw new AuthenticationException("User ID or recovery code is wrong.");
        StudentUser p = (StudentUser) u;
        if (p.isResetLocked())
            throw new AuthenticationException("Too many wrong recovery codes. Please wait 10 minutes and try again.");
        if (!p.checkRecoveryCode(code)) {
            p.recordFailedReset();
            throw new AuthenticationException("User ID or recovery code is wrong.");
        }
        p.clearFailedResets();
        p.setPlainPassword(newPassword);
        String fresh = p.newRecoveryCode();
        save();
        return fresh;
    }

    // =====================================================================
    // Stops and roads
    // =====================================================================

    public synchronized void addStop(BusStop s) throws InvalidInputException {
        if (findStopIndex(s.getStopId()) >= 0)
            throw new InvalidInputException("Stop " + s.getStopId() + " already exists.");
        if (stopCount == MAX_STOPS)
            throw new InvalidInputException("Stop limit of " + MAX_STOPS + " reached.");
        stops[stopCount] = s;
        stopCount++;
    }

    public synchronized int getStopCount() { return stopCount; }
    public synchronized BusStop getStop(int i) { return stops[i]; }

    public synchronized int findStopIndex(String stopId) {
        if (stopId == null) return -1;
        for (int i = 0; i < stopCount; i++) {
            if (stops[i].getStopId().equalsIgnoreCase(stopId.trim())) return i;
        }
        return -1;
    }

    public synchronized BusStop findStop(String stopId) {
        int i = findStopIndex(stopId);
        return i < 0 ? null : stops[i];
    }

    public synchronized String stopName(String stopId) {
        BusStop s = findStop(stopId);
        return s == null ? stopId : s.getName();
    }

    /** Add a two-way road between two stops. */
    public synchronized void addRoad(String fromId, String toId, double km) throws InvalidInputException {
        int a = findStopIndex(fromId);
        int b = findStopIndex(toId);
        if (a < 0 || b < 0) throw new InvalidInputException("Road uses an unknown stop: " + fromId + " / " + toId);
        if (a == b || km <= 0) throw new InvalidInputException("Road " + fromId + "-" + toId + " is not valid.");
        distance[a][b] = km;
        distance[b][a] = km;
    }

    public synchronized double getDistance(int a, int b) { return distance[a][b]; }

    // =====================================================================
    // Dijkstra's shortest path using only arrays
    // =====================================================================

    /** Returns the shortest route between two stop indexes, or null if not connected. */
    public synchronized Route shortestPath(int from, int to) {
        if (from < 0 || to < 0 || from >= stopCount || to >= stopCount) return null;
        if (from == to) return new Route(new int[] { from }, 0);

        double[] best = new double[stopCount];
        int[] previous = new int[stopCount];
        boolean[] done = new boolean[stopCount];
        for (int i = 0; i < stopCount; i++) {
            best[i] = Double.MAX_VALUE;
            previous[i] = -1;
        }
        best[from] = 0;

        for (int round = 0; round < stopCount; round++) {
            // pick the closest unfinished stop
            int u = -1;
            for (int i = 0; i < stopCount; i++) {
                if (!done[i] && best[i] != Double.MAX_VALUE && (u == -1 || best[i] < best[u])) u = i;
            }
            if (u == -1 || u == to) break;
            done[u] = true;
            // relax its neighbours
            for (int v = 0; v < stopCount; v++) {
                if (distance[u][v] > 0 && !done[v] && best[u] + distance[u][v] < best[v]) {
                    best[v] = best[u] + distance[u][v];
                    previous[v] = u;
                }
            }
        }
        if (best[to] == Double.MAX_VALUE) return null;

        // rebuild the path backwards from previous[]
        int length = 0;
        for (int at = to; at != -1; at = previous[at]) length++;
        int[] path = new int[length];
        int pos = length - 1;
        for (int at = to; at != -1; at = previous[at]) {
            path[pos] = at;
            pos--;
        }
        return new Route(path, best[to]);
    }

    public synchronized Route shortestPath(String fromId, String toId) {
        return shortestPath(findStopIndex(fromId), findStopIndex(toId));
    }

    /** Driving time at 20 km/h plus 1 minute per stop passed on the way. */
    public int etaMinutes(Route route) {
        if (route == null) return -1;
        return (int) Math.ceil(route.getTotalKm() / SPEED_KMH * 60.0) + route.getStopsPassed();
    }

    /** ETA for one bus: uses that bus's own speed and time per stop (StandardLoopBus / ExpressLoopBus). */
    public int etaMinutes(LoopBus b, Route route) {
        if (route == null) return -1;
        if (b == null) return etaMinutes(route);
        return (int) Math.ceil(route.getTotalKm() / b.getSpeedKmh() * 60.0 + route.getStopsPassed() * b.getMinutesPerStop());
    }

    // =====================================================================
    // Official shuttle routes and loop paths
    // =====================================================================

    public synchronized void addShuttleRoute(ShuttleRoute r) throws InvalidInputException {
        if (findShuttleRoute(r.getCode()) != null) throw new InvalidInputException("Route " + r.getCode() + " already exists.");
        for (int i = 0; i < r.getStopCount(); i++) {
            if (findStopIndex(r.getStopId(i)) < 0)
                throw new InvalidInputException("Route " + r.getCode() + " uses unknown stop " + r.getStopId(i));
            String next = r.getStopId((i + 1) % r.getStopCount());
            if (shortestPath(r.getStopId(i), next) == null)
                throw new InvalidInputException("Route " + r.getCode() + ": no road from " + r.getStopId(i) + " to " + next);
        }
        if (routeCount == routes.length) {
            ShuttleRoute[] bigger = new ShuttleRoute[routes.length * 2];
            for (int i = 0; i < routeCount; i++) bigger[i] = routes[i];
            routes = bigger;
        }
        routes[routeCount] = r;
        routeCount++;
    }

    public synchronized int getRouteCount() { return routeCount; }
    public synchronized ShuttleRoute getShuttleRoute(int i) { return routes[i]; }

    public synchronized ShuttleRoute findShuttleRoute(String code) {
        if (code == null) return null;
        for (int i = 0; i < routeCount; i++) {
            if (routes[i].getCode().equalsIgnoreCase(code.trim())) return routes[i];
        }
        return null;
    }

    /**
     * Codes of the loops that can take a passenger from stopA to stopB, e.g. "A, B", or "" if none.
     * The loop never ends, so both directions serve every pair of stops (see ShuttleRoute.servesTrip).
     */
    public synchronized String routesServing(String stopA, String stopB) {
        String text = "";
        for (int i = 0; i < routeCount; i++) {
            if (routes[i].servesTrip(stopA, stopB)) text += (text.isEmpty() ? "" : ", ") + routes[i].getCode();
        }
        return text;
    }

    /**
     * The path a bus on route r drives from one stop to another, following the
     * route's loop order. Each leg between two route stops uses shortestPath()
     * (Dijkstra). If the start is not on the route, the bus first drives to the
     * route's first stop. Returns null if a leg is not connected.
     */
    public synchronized Route loopPath(ShuttleRoute r, String fromId, String toId) {
        int to = r.indexOf(toId);
        if (to < 0) return null;
        int[] temp = new int[stopCount * (r.getStopCount() + 1) + 2];
        int n = 0;
        double km = 0;
        int pos = r.indexOf(fromId);
        String at = fromId;
        if (pos < 0) {            // not on the route yet: join it at its first stop
            pos = 0;
        } else if (pos == to) {   // already there
            return new Route(new int[] { findStopIndex(fromId) }, 0);
        } else {
            pos = (pos + 1) % r.getStopCount();
        }
        temp[n++] = findStopIndex(fromId);
        for (int guard = 0; guard <= r.getStopCount(); guard++) {
            String next = r.getStopId(pos);
            Route leg = shortestPath(at, next);
            if (leg == null) return null;
            for (int i = 1; i < leg.getLength(); i++) temp[n++] = leg.getStopIndex(i);
            km += leg.getTotalKm();
            at = next;
            if (pos == to) break;
            pos = (pos + 1) % r.getStopCount();
        }
        int[] path = new int[n];
        for (int i = 0; i < n; i++) path[i] = temp[i];
        return new Route(path, km);
    }

    /** Path from a bus's current stop to a stop, along the bus's route. */
    public synchronized Route busPath(LoopBus b, String toId) {
        ShuttleRoute r = findShuttleRoute(b.getRouteCode());
        if (r == null) return shortestPath(b.getCurrentStopId(), toId);
        return loopPath(r, b.getCurrentStopId(), toId);
    }

    // =====================================================================
    // Service hours (from the UM shuttle notes)
    // =====================================================================

    public synchronized boolean isDemoMode() { return demoMode; }

    /** Used by FileManager when loading (does not save). */
    public synchronized void setDemoModeQuietly(boolean on) { demoMode = on; }

    public synchronized boolean isSimulationMode() { return simulationMode; }
    public synchronized void setSimulationQuietly(boolean on) { simulationMode = on; }

    public synchronized void setSimulationMode(boolean on) {
        simulationMode = on;
        log("SIM", on ? "Simulation started" : "Simulation stopped");
        save();
    }

    public synchronized boolean isShortcutMode() { return shortcutMode; }
    public synchronized void setShortcutQuietly(boolean on) { shortcutMode = on; }

    public synchronized void setShortcutMode(boolean on) {
        shortcutMode = on;
        if (!on) for (int i = 0; i < busCount; i++) buses[i].setShortcutTo(null);
        log("FLEET", on ? "Shortcut advisories turned on" : "Shortcut advisories turned off");
        save();
    }

    /**
     * The road a bus will drive to a stop: the shortest road if the driver took
     * the shortcut advisory to that stop, otherwise along its route.
     */
    public synchronized Route drivePath(LoopBus b, String toId) {
        if (shortcutMode && toId.equals(b.getShortcutTo())) return shortestPath(b.getCurrentStopId(), toId);
        return busPath(b, toId);
    }

    /** The first STOP in a bus's queue, or null. */
    public synchronized String nextRequiredStop(String plate) {
        String[][] q = getDriverQueue(plate);
        for (int i = 0; i < q.length; i++) if (q[i][2].equals("STOP")) return q[i][0];
        return null;
    }

    /**
     * Shortcut advisory. The bus normally follows its route and skips empty
     * stops. When the road to the next required stop along the route is at
     * least getMinShortcutKm() longer (1 km, or 0.5 km for an express bus) than the shortest road (Dijkstra), the driver
     * is offered the shortcut. The route stops in between are safe to miss,
     * because the next required stop is the first one with anyone to pick up
     * or drop off. Returns {route path, shortcut path} or null if no offer
     * (shortcuts off, nothing to save, already taken, or the driver said no).
     */
    public synchronized Route[] shortcutOffer(LoopBus b) {
        if (!shortcutMode || b == null || !b.isActive()) return null;
        String next = nextRequiredStop(b.getPlateNumber());
        if (next == null || next.equals(b.getCurrentStopId())) return null;
        if (next.equals(b.getShortcutTo()) || next.equals(b.getDeclinedTo())) return null;
        Route along = busPath(b, next);
        Route shortWay = shortestPath(b.getCurrentStopId(), next);
        if (along == null || shortWay == null) return null;
        if (along.getTotalKm() - shortWay.getTotalKm() < b.getMinShortcutKm()) return null;   // depends on the kind of bus
        return new Route[] { along, shortWay };
    }

    /** The driver answers the advisory: take = true takes the shortcut, false stays on the route. */
    public synchronized String answerShortcut(DriverUser driver, boolean take) throws InvalidInputException {
        LoopBus b = findBus(driver.getBusPlate());
        if (b == null) throw new InvalidInputException("You have no bus.");
        String next = nextRequiredStop(b.getPlateNumber());
        if (take && shortcutOffer(b) == null) throw new InvalidInputException("There is no shortcut to take right now.");
        if (next == null) throw new InvalidInputException("There is no next stop.");
        if (take) {
            b.setShortcutTo(next);
            log(b.getPlateNumber(), "Shortcut taken to " + stopName(next));
            return "Shortcut to " + stopName(next) + ". The empty stops in between are skipped.";
        }
        b.setShortcutTo(null);
        b.setDeclinedTo(next);
        log(b.getPlateNumber(), "Stayed on the route to " + stopName(next));
        return "Staying on the route to " + stopName(next) + ".";
    }

    public synchronized void setDemoMode(boolean on) {
        demoMode = on;
        save();
    }

    /**
     * {state, message}: state is OPEN, PRAYER or CLOSED.
     * No buses on weekends, during Friday prayer (12:30-2:30 PM) and outside 7:30 AM - 10:00 PM.
     */
    public synchronized String[] serviceStatus() {
        LocalDateTime t = clock();
        java.time.DayOfWeek day = t.getDayOfWeek();
        int minutes = t.getHour() * 60 + t.getMinute();
        if (day == java.time.DayOfWeek.SATURDAY || day == java.time.DayOfWeek.SUNDAY)
            return new String[] { "CLOSED", "No shuttle service on weekends. Buses run Monday to Friday." };
        if (day == java.time.DayOfWeek.FRIDAY && minutes >= 12 * 60 + 30 && minutes < 14 * 60 + 30)
            return new String[] { "PRAYER", "Friday prayer break: no shuttles from 12:30 PM to 2:30 PM." };
        if (minutes < 7 * 60 + 30 || minutes >= 22 * 60 + 30)
            return new String[] { "CLOSED", "Outside service hours. Shuttles run 7:30 AM to 10:00 PM." };
        return new String[] { "OPEN", "Shuttles are running." };
    }

    /** Friday prayer reminder for today, or null when it is not Friday. */
    public synchronized String fridayReminder() {
        LocalDateTime t = clock();
        if (t.getDayOfWeek() != java.time.DayOfWeek.FRIDAY) return null;
        int minutes = t.getHour() * 60 + t.getMinute();
        if (minutes < 11 * 60 + 30) return "Today is Friday: no shuttles from 12:30 PM to 2:30 PM for Friday prayer.";
        if (minutes < 12 * 60 + 30) return "Friday prayer break starts at 12:30 PM. Shuttles stop until 2:30 PM, so plan your trip now.";
        if (minutes < 14 * 60 + 30) return "Friday prayer break now. Shuttles start again at 2:30 PM.";
        return null;
    }

    /** The loop's name ("A" or "B"), or the code itself if it is not a loop. */
    public synchronized String loopName(String code) {
        ShuttleRoute r = findShuttleRoute(code);
        return r == null ? code : r.getName();
    }

    /** Length of one full lap of a loop (every leg by the shortest road), in km. */
    public synchronized double lapKm(ShuttleRoute r) {
        double km = 0;
        for (int i = 0; i < r.getStopCount(); i++) {
            Route leg = shortestPath(r.getStopId(i), r.getStopId((i + 1) % r.getStopCount()));
            if (leg != null) km += leg.getTotalKm();
        }
        return km;
    }

    /** Minutes for one full lap at standard speed if the bus stopped at every stop. */
    public synchronized int lapMinutes(ShuttleRoute r) {
        return (int) Math.ceil(lapKm(r) / SPEED_KMH * 60.0) + r.getStopCount();
    }

    /** Number of buses in service on a loop. */
    public synchronized int activeBusesOn(ShuttleRoute r) {
        int n = 0;
        for (int i = 0; i < busCount; i++) {
            if (buses[i].isActive() && buses[i].getRouteCode().equalsIgnoreCase(r.getCode())) n++;
        }
        return n;
    }

    /** Average minutes between two buses at one stop (the lap time shared by the buses), or -1 if none run. */
    public synchronized int headwayMinutes(ShuttleRoute r) {
        int n = activeBusesOn(r);
        if (n == 0) return -1;
        return (int) Math.ceil(lapMinutes(r) / (double) n);
    }

    /** Minutes until the next bus on a loop reaches a stop (the nearest active bus along the loop), or -1. */
    public synchronized int nextBusMinutes(ShuttleRoute r, String stopId) {
        LoopBus b = nextBusAt(r, stopId);
        return b == null ? -1 : etaMinutes(b, busPath(b, stopId));
    }

    /**
     * The trip options shown on the booking screen, one row per loop that serves the trip:
     * {loop code, stops on the ride, minutes until the next bus reaches the pickup (-1 = none),
     * free seats on that bus (-1 = none)}. Sorted by the shortest ride first.
     */
    public synchronized String[][] tripOptions(String pickupId, String dropoffId) {
        String[][] rows = new String[routeCount][];
        int n = 0;
        for (int i = 0; i < routeCount; i++) {
            ShuttleRoute r = routes[i];
            if (!r.servesTrip(pickupId, dropoffId)) continue;
            int len = r.getStopCount();
            int hops = (r.indexOf(dropoffId) - r.indexOf(pickupId) + len) % len;   // loop stops on the ride
            LoopBus next = nextBusAt(r, pickupId);
            int wait = next == null ? -1 : etaMinutes(next, busPath(next, pickupId));
            rows[n++] = new String[] { r.getCode(), String.valueOf(hops), String.valueOf(wait),
                    String.valueOf(next == null ? -1 : next.getFreeSeats()) };
        }
        // shortest ride first (insertion sort on plain arrays)
        for (int i = 1; i < n; i++) {
            String[] row = rows[i];
            int j = i - 1;
            while (j >= 0 && Integer.parseInt(rows[j][1]) > Integer.parseInt(row[1])) { rows[j + 1] = rows[j]; j--; }
            rows[j + 1] = row;
        }
        String[][] result = new String[n][];
        for (int i = 0; i < n; i++) result[i] = rows[i];
        return result;
    }

    /**
     * Every stop a bus passes when it drives through the given stops in order, filling each gap
     * with the shortest road (Dijkstra). Used by the website to draw lines that follow real roads.
     */
    public synchronized Route roadPathThrough(String[] stopIds, int count) {
        int[] temp = new int[stopCount * (count + 1) + 1];
        int n = 0;
        double km = 0;
        for (int i = 0; i < count; i++) {
            int idx = findStopIndex(stopIds[i]);
            if (idx < 0) continue;
            if (n == 0) { temp[n++] = idx; continue; }
            Route leg = shortestPath(stops[temp[n - 1]].getStopId(), stopIds[i]);
            if (leg == null) { temp[n++] = idx; continue; }
            for (int k = 1; k < leg.getLength(); k++) temp[n++] = leg.getStopIndex(k);
            km += leg.getTotalKm();
        }
        int[] path = new int[n];
        for (int i = 0; i < n; i++) path[i] = temp[i];
        return new Route(path, km);
    }

    /** The active bus on a loop that reaches a stop first, or null if none runs. */
    public synchronized LoopBus nextBusAt(ShuttleRoute r, String stopId) {
        LoopBus best = null;
        int bestEta = -1;
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (!b.isActive() || !b.getRouteCode().equalsIgnoreCase(r.getCode())) continue;
            int eta = etaMinutes(b, busPath(b, stopId));
            if (eta >= 0 && (best == null || eta < bestEta)) { best = b; bestEta = eta; }
        }
        return best;
    }

    /** One line about a loop, e.g. "Clockwise loop: 21.2 km, 3 buses, a bus about every 32 min (less when stops are skipped)". */
    public synchronized String loopInfo(ShuttleRoute r) {
        int n = activeBusesOn(r);
        String text = "Bus " + r.getCode() + " (UM Central towards " + stopName(r.getStopId(1)) + ")"
                + String.format(": %.1f km per lap, ", lapKm(r));
        if (n == 0) return text + "no bus running now";
        return text + n + " bus" + (n > 1 ? "es" : "") + " running, a bus about every " + headwayMinutes(r)
                + " min at each stop (less when empty stops are skipped)";
    }

    // =====================================================================
    // Buses
    // =====================================================================

    public synchronized void addBus(LoopBus b) throws InvalidInputException {
        if (findBus(b.getPlateNumber()) != null)
            throw new InvalidInputException("Bus " + b.getPlateNumber() + " already exists.");
        if (busCount == MAX_BUSES)
            throw new InvalidInputException("Fleet limit of " + MAX_BUSES + " buses reached.");
        if (findStopIndex(b.getCurrentStopId()) < 0)
            throw new InvalidInputException("Bus " + b.getPlateNumber() + " is at unknown stop " + b.getCurrentStopId());
        if (findShuttleRoute(b.getRouteCode()) == null)
            throw new InvalidInputException("Bus " + b.getPlateNumber() + " uses unknown route " + b.getRouteCode());
        if (b.getOnboard() < 0 || b.getOnboard() > b.getCapacity())
            throw new InvalidInputException("Bus " + b.getPlateNumber() + " has an impossible passenger count.");
        buses[busCount] = b;
        busCount++;
    }

    /** Add-bus form: add a new bus from text fields. It starts at the first stop of its route. */
    public synchronized LoopBus addBus(String plate, String capacityText, String routeCode, String busType) throws InvalidInputException {
        plate = clean(plate).toUpperCase();
        if (plate.isEmpty()) throw new InvalidInputException("Plate number is required.");
        int capacity;
        try {
            capacity = Integer.parseInt(clean(capacityText));
        } catch (NumberFormatException e) {
            throw new InvalidInputException("Capacity must be a whole number.");
        }
        if (capacity < 1 || capacity > 100) throw new InvalidInputException("Capacity must be between 1 and 100.");
        ShuttleRoute route = findShuttleRoute(routeCode);
        if (route == null) throw new InvalidInputException("Please choose a route for the bus.");
        String stopId = route.getStopId(0);

        int maxId = 0;
        for (int i = 0; i < busCount; i++) {
            try {
                int n = Integer.parseInt(buses[i].getBusId().substring(1));
                if (n > maxId) maxId = n;
            } catch (Exception e) {
                // ignore IDs that are not B + number
            }
        }
        String id = "B" + (maxId + 1 < 10 ? "0" : "") + (maxId + 1);
        LoopBus b = LoopBus.create(busType, id, plate, capacity, 0, LoopBus.ACTIVE, stopId, route.getCode());
        addBus(b);
        log(plate, "Bus added to route " + route.getCode() + " at " + stopName(stopId));
        save();
        return b;
    }

    public synchronized int getBusCount() { return busCount; }
    public synchronized LoopBus getBus(int i) { return buses[i]; }

    public synchronized LoopBus findBus(String plate) {
        if (plate == null) return null;
        for (int i = 0; i < busCount; i++) {
            if (buses[i].getPlateNumber().equalsIgnoreCase(plate.trim())) return buses[i];
        }
        return null;
    }

    public synchronized int countActiveBookings(String plate) {
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].isActive() && bookings[i].getBusPlate().equalsIgnoreCase(plate)) n++;
        }
        return n;
    }

    /** Fleet safety: a bus with active bookings cannot be removed. */
    public synchronized void removeBus(String plate) throws InvalidInputException {
        int target = -1;
        for (int i = 0; i < busCount; i++) {
            if (buses[i].getPlateNumber().equalsIgnoreCase(plate)) target = i;
        }
        if (target == -1) throw new InvalidInputException("Bus " + plate + " not found.");
        int active = countActiveBookings(plate);
        if (active > 0)
            throw new InvalidInputException("Bus " + plate + " still has " + active + " active booking(s). It cannot be removed.");
        for (int i = target; i < busCount - 1; i++) {
            buses[i] = buses[i + 1];
        }
        buses[busCount - 1] = null;
        busCount--;
        log(plate, "Bus removed from the fleet");
        save();
    }

    /**
     * A driver adds a bus. If the driver's own bus is no longer in the fleet
     * (for example they removed it), the new bus becomes their bus.
     */
    public synchronized LoopBus addBusForDriver(DriverUser driver, String plate, String capacityText, String routeCode,
                                                String busType) throws InvalidInputException {
        LoopBus b = addBus(plate, capacityText, routeCode, busType);
        if (findBus(driver.getBusPlate()) == null) {
            driver.setBusPlate(b.getPlateNumber());
            log(b.getPlateNumber(), "Assigned to driver " + driver.getUserId());
            save();
        }
        return b;
    }

    /** Fleet safety for drivers: a driver may only remove their own bus. */
    public synchronized void removeOwnBus(DriverUser driver, String plate) throws InvalidInputException {
        if (plate == null || !plate.trim().equalsIgnoreCase(driver.getBusPlate()))
            throw new InvalidInputException("You can only remove your own bus (" + driver.getBusPlate() + ").");
        removeBus(driver.getBusPlate());
    }

    /** Start / end shift: a driver takes only their own bus in or out of service. */
    public synchronized String toggleOwnService(DriverUser driver, String plate) throws InvalidInputException {
        if (plate == null || !plate.trim().equalsIgnoreCase(driver.getBusPlate()))
            throw new InvalidInputException("You can only start or end the shift of your own bus (" + driver.getBusPlate() + ").");
        return toggleService(driver.getBusPlate());
    }

    /**
     * No-show: passengers are boarded automatically when the bus arrives, so while the bus is
     * still at that stop the driver can mark a passenger who was not there. Only for the driver's
     * own bus, a BOARDED booking, and only while the bus is still at its pickup stop.
     * The seat is freed, and a connecting trip that was waiting for this one is cancelled.
     */
    public synchronized Booking markNoShow(DriverUser driver, String bookingId) throws InvalidInputException {
        Booking bk = findBooking(bookingId == null ? "" : bookingId.trim());
        LoopBus bus = findBus(driver.getBusPlate());
        if (bk == null || bus == null || !bk.getBusPlate().equalsIgnoreCase(bus.getPlateNumber()))
            throw new InvalidInputException("Booking " + bookingId + " is not on your bus.");
        if (!Booking.BOARDED.equals(bk.getStatus()))
            throw new InvalidInputException("Booking " + bk.getBookingId() + " is " + bk.getStatus()
                    + ". Only a passenger who just boarded can be marked as a no-show.");
        if (!bk.getPickupStopId().equalsIgnoreCase(bus.getCurrentStopId()))
            throw new InvalidInputException("Your bus has already left " + stopName(bk.getPickupStopId())
                    + ". A no-show can only be marked at the pickup stop.");
        bk.setStatus(Booking.NO_SHOW);
        bus.dropOne();
        Booking next = findBooking(bk.getNextLeg());
        if (next != null && Booking.WAITING.equals(next.getStatus())) next.setStatus(Booking.CANCELLED);
        log(bus.getPlateNumber(), "No-show: " + bk.getBookingId() + " at " + stopName(bk.getPickupStopId()) + ", seat freed");
        assignWaitingLegs();
        save();
        return bk;
    }

    /** Bookings on a bus that match a status and a stop (pickup or drop-off), for the driver's boarding list. */
    public synchronized Booking[] bookingsAt(String plate, String status, String stopId, boolean byPickup) {
        Booking[] temp = new Booking[bookingCount];
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            String stop = byPickup ? bk.getPickupStopId() : bk.getDropoffStopId();
            if (bk.getBusPlate().equalsIgnoreCase(plate) && bk.getStatus().equals(status) && stop.equalsIgnoreCase(stopId)) {
                temp[n++] = bk;
            }
        }
        Booking[] result = new Booking[n];
        for (int i = 0; i < n; i++) result[i] = temp[i];
        return result;
    }

    /**
     * AI camera count from the driver's phone: the number of people the
     * on-device AI model sees on the bus. Uses the same rules as the CCTV
     * count (whole number between 0 and the bus capacity).
     */
    public synchronized void updateOccupancyFromCamera(DriverUser driver, String countText) throws InvalidInputException {
        int count;
        try {
            count = Integer.parseInt(clean(countText));
        } catch (NumberFormatException e) {
            throw new InvalidInputException("The camera count must be a whole number.");
        }
        LoopBus b = findBus(driver.getBusPlate());
        if (b == null) throw new InvalidInputException("Your bus " + driver.getBusPlate() + " is not in the fleet.");
        if (b.getOnboard() == count) return;          // nothing changed: do not rewrite the files
        updateOccupancy(b.getPlateNumber(), count, 0);
    }

    /** Take a bus in or out of service. Returns the new status. */
    public synchronized String toggleService(String plate) throws InvalidInputException {
        LoopBus b = findBus(plate);
        if (b == null) throw new InvalidInputException("Bus " + plate + " not found.");
        if (b.isActive()) {
            int active = countActiveBookings(plate);
            if (active > 0)
                throw new InvalidInputException("Bus " + plate + " still has " + active + " active booking(s). It cannot go out of service.");
            b.setStatus(LoopBus.OUT_OF_SERVICE);
        } else {
            b.setStatus(LoopBus.ACTIVE);
        }
        log(b.getPlateNumber(), "Status changed to " + b.getStatus());
        assignWaitingLegs();
        save();
        return b.getStatus();
    }

    /** CCTV simulator: set the number of people on board from a camera count. */
    public synchronized void updateOccupancy(String plate, int seated, int standing) throws InvalidInputException {
        LoopBus b = findBus(plate);
        if (b == null) throw new InvalidInputException("Bus " + plate + " not found.");
        if (seated < 0 || standing < 0)
            throw new InvalidInputException("CCTV counts cannot be negative.");
        int total = seated + standing;
        if (total > b.getCapacity())
            throw new InvalidInputException("CCTV count " + total + " is over the capacity of " + b.getCapacity()
                    + " for bus " + b.getPlateNumber() + ".");
        b.setOnboard(total);
        log(b.getPlateNumber(), "CCTV count set to " + total + " (" + seated + " seated, " + standing + " standing)");
        assignWaitingLegs();
        save();
    }

    /** CCTV simulator from text input (console / web). */
    public synchronized void updateOccupancy(String plate, String seatedText, String standingText) throws InvalidInputException {
        int seated, standing;
        try {
            seated = Integer.parseInt(clean(seatedText));
            standing = Integer.parseInt(clean(standingText));
        } catch (NumberFormatException e) {
            throw new InvalidInputException("CCTV counts must be whole numbers.");
        }
        updateOccupancy(plate, seated, standing);
    }

    // =====================================================================
    // Bookings
    // =====================================================================

    /** Adds a booking record (used by bookRide and by FileManager when loading). */
    public synchronized void addBooking(Booking bk) throws InvalidInputException {
        if (findStopIndex(bk.getPickupStopId()) < 0 || findStopIndex(bk.getDropoffStopId()) < 0)
            throw new InvalidInputException("Booking " + bk.getBookingId() + " uses an unknown stop.");
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].getBookingId().equals(bk.getBookingId()))
                throw new InvalidInputException("Booking " + bk.getBookingId() + " already exists.");
        }
        if (bookingCount == bookings.length) {
            Booking[] bigger = new Booking[bookings.length * 2];
            for (int i = 0; i < bookingCount; i++) bigger[i] = bookings[i];
            bookings = bigger;
        }
        bookings[bookingCount] = bk;
        bookingCount++;
    }

    public synchronized int getBookingCount() { return bookingCount; }
    public synchronized Booking getBooking(int i) { return bookings[i]; }

    /**
     * The passenger's current trip: a CONFIRMED or BOARDED booking first, otherwise a
     * connecting trip that is still WAITING. Null if the passenger has no open trip.
     */
    public synchronized Booking getActiveBooking(String passengerId) {
        for (int i = bookingCount - 1; i >= 0; i--) {
            if (bookings[i].getPassengerId().equalsIgnoreCase(passengerId) && bookings[i].isActive()) return bookings[i];
        }
        for (int i = bookingCount - 1; i >= 0; i--) {
            if (bookings[i].getPassengerId().equalsIgnoreCase(passengerId) && bookings[i].isOpen()) return bookings[i];
        }
        return null;
    }

    public synchronized Booking findBooking(String bookingId) {
        if (bookingId == null || bookingId.isEmpty()) return null;
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].getBookingId().equals(bookingId)) return bookings[i];
        }
        return null;
    }

    /** The first leg whose connecting trip is the given booking, or null. */
    public synchronized Booking previousLeg(Booking bk) {
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].getNextLeg().equals(bk.getBookingId())) return bookings[i];
        }
        return null;
    }

    /** Stop where a passenger can change from one route to another, preferring UM Central. Null if none. */
    public synchronized String findTransferStop(String pickupId, String dropoffId) {
        String best = null;
        for (int i = 0; i < stopCount; i++) {
            String hub = stops[i].getStopId();
            if (hub.equals(pickupId) || hub.equals(dropoffId)) continue;
            if (routesServing(pickupId, hub).isEmpty() || routesServing(hub, dropoffId).isEmpty()) continue;
            if (stops[i].getName().equalsIgnoreCase("UM Central")) return hub;
            if (best == null) best = hub;
        }
        return best;
    }

    /**
     * Picks a bus for a trip (business rules 3-5): the active bus with a free seat
     * that gets the passenger to the drop-off soonest, counting the time to reach
     * the pickup along its loop plus the ride itself. Both directions serve every
     * stop, so this also chooses clockwise or counter-clockwise.
     * Returns {chosen, nearestAny}; pathOut[0] receives the chosen bus's path to the pickup.
     */
    private LoopBus[] chooseBus(String pid, String did, Route[] pathOut) throws BusFullException {
        LoopBus nearestAny = null;
        LoopBus chosen = null;
        double nearestAnyKm = Double.MAX_VALUE;
        double chosenKm = Double.MAX_VALUE;
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (!b.isActive()) continue;
            ShuttleRoute line = findShuttleRoute(b.getRouteCode());
            if (line == null || !line.servesTrip(pid, did)) continue;
            Route r = drivePath(b, pid);
            Route ride = loopPath(line, pid, did);
            if (r == null || ride == null) continue;
            double km = etaMinutes(b, r) + etaMinutes(b, ride);   // minutes until the passenger arrives
            // Reassignment rule
            if (km < nearestAnyKm) { nearestAnyKm = km; nearestAny = b; }
            if (!b.isFull() && km < chosenKm) { chosenKm = km; chosen = b; pathOut[0] = r; }
        }
        if (nearestAny == null)
            throw new BusFullException("No shuttle is running on the loop right now.");
        if (chosen == null)
            throw new BusFullException("All active shuttles are at 100% capacity. Please try again in a few minutes.");
        return new LoopBus[] { chosen, nearestAny };
    }

    // =====================================================================
    // Compare Nearby Stops
    // =====================================================================

    /**
     * Compare Nearby Stops: a student between two stops gives the walking time to
     * each and the destination. For each stop, every active bus with a free seat is
     * checked: the student can only catch it if it arrives after they have walked
     * there; otherwise they wait for that bus's next lap. Returns {option A, option B,
     * best} (best is A or B, or null when no bus can be caught from either stop).
     */
    public synchronized StopOption[] compareStops(String stopA, String walkA, String stopB, String walkB, String dropoff)
            throws InvalidStopSelectionException, InvalidInputException {
        int a = findStopIndex(stopA), b = findStopIndex(stopB), d = findStopIndex(dropoff);
        if (a < 0 || b < 0 || d < 0) throw new InvalidStopSelectionException("Please choose two stops and a destination.");
        if (a == b) throw new InvalidStopSelectionException("Choose two different stops to compare.");
        if (a == d || b == d)
            throw new InvalidStopSelectionException("The destination must be different from both stops you compare.");
        StopOption optA = bestOptionFrom(stops[a].getStopId(), parseWalk(walkA), stops[d].getStopId());
        StopOption optB = bestOptionFrom(stops[b].getStopId(), parseWalk(walkB), stops[d].getStopId());
        StopOption best = null;
        if (optA.isBetterThan(optB)) best = optA;
        else if (optB.hasBus()) best = optB;
        return new StopOption[] { optA, optB, best };
    }

    private int parseWalk(String text) throws InvalidInputException {
        try {
            int m = Integer.parseInt(clean(text));
            if (m < 0 || m > 60) throw new InvalidInputException("Walking time must be 0 to 60 minutes.");
            return m;
        } catch (NumberFormatException e) {
            throw new InvalidInputException("Walking time must be a whole number of minutes.");
        }
    }

    /** The bus that gets the student from this stop to the destination soonest. */
    private StopOption bestOptionFrom(String stopId, int walk, String dropoff) {
        StopOption best = new StopOption(stopId, walk, null, null, -1, -1, 0);
        for (int i = 0; i < busCount; i++) {
            LoopBus bus = buses[i];
            if (!bus.isActive() || bus.isFull()) continue;
            ShuttleRoute line = findShuttleRoute(bus.getRouteCode());
            if (line == null || !line.servesTrip(stopId, dropoff)) continue;
            int arrives = etaMinutes(bus, busPath(bus, stopId));
            int ride = etaMinutes(bus, loopPath(line, stopId, dropoff));
            if (arrives < 0 || ride < 0) continue;
            int lap = (int) Math.ceil(lapKm(line) / bus.getSpeedKmh() * 60.0 + line.getStopCount() * bus.getMinutesPerStop());
            while (arrives < walk) arrives += lap;      // missed it: catch it on its next lap
            StopOption o = new StopOption(stopId, walk, bus.getPlateNumber(), line.getCode(), arrives, ride, bus.getFreeSeats());
            if (o.isBetterThan(best)) best = o;
        }
        return best;
    }

    /** The passenger's most recent booking of any status, or null. */
    public synchronized Booking getLatestBooking(String passengerId) {
        for (int i = bookingCount - 1; i >= 0; i--) {
            if (bookings[i].getPassengerId().equalsIgnoreCase(passengerId)) return bookings[i];
        }
        return null;
    }

    /**
     * Book a ride. Applies the service-hours rule and business rules 1-5:
     * valid route, one active booking, capacity lock, nearest bus with reassignment, no seat anywhere.
     * Only buses whose loop serves both stops are considered, and
     * the bus that gets the passenger to the drop-off soonest wins.
     */
    public synchronized Booking bookRide(String passengerId, String pickupId, String dropoffId)
            throws InvalidStopSelectionException, DuplicateBookingException, BusFullException, ServiceUnavailableException {
        String[] service = serviceStatus();
        if (!service[0].equals("OPEN") && !demoMode) throw new ServiceUnavailableException(service[1]);

        int p = findStopIndex(pickupId);
        int d = findStopIndex(dropoffId);
        if (p < 0 || d < 0)
            throw new InvalidStopSelectionException("Please choose a valid pickup and dropoff stop.");
        if (p == d)
            throw new InvalidStopSelectionException("Pickup and dropoff cannot be the same stop (" + stops[p].getName() + ").");
        String pid = stops[p].getStopId();
        String did = stops[d].getStopId();
        String serving = routesServing(pid, did);
        String hub = serving.isEmpty() ? findTransferStop(pid, did) : null;
        if (serving.isEmpty() && hub == null)
            throw new InvalidStopSelectionException("No shuttle route connects " + stops[p].getName() + " and "
                    + stops[d].getName() + ", even with one change of bus.");

        Booking existing = getActiveBooking(passengerId);
        if (existing != null)
            throw new DuplicateBookingException("You already have an active booking (" + existing.getBookingId() + ", "
                    + existing.getStatus() + "). Cancel it before booking again.");

        String legEnd = serving.isEmpty() ? hub : did;       // first bus goes to the drop-off, or to the change stop
        if (hub != null) {
            // the second part must have a running bus too, otherwise the passenger would be stranded
            boolean secondLegRuns = false;
            for (int i = 0; i < busCount; i++) {
                ShuttleRoute line = findShuttleRoute(buses[i].getRouteCode());
                if (buses[i].isActive() && line != null && line.servesTrip(hub, did)) secondLegRuns = true;
            }
            if (!secondLegRuns)
                throw new BusFullException("No shuttle is running on route " + routesServing(hub, did)
                        + " for the second part of this trip.");
        }

        Route[] path = new Route[1];
        LoopBus[] pick = chooseBus(pid, legEnd, path);
        LoopBus chosen = pick[0];
        String note = "";
        if (pick[1] != chosen) note = "Reassigned: " + pick[1].getPlateNumber() + " is full";

        Booking bk = new Booking("BK" + nextBookingNo, passengerId, pid, legEnd,
                chosen.getPlateNumber(), Booking.CONFIRMED, etaMinutes(chosen, path[0]), now(), note);
        nextBookingNo++;
        Booking second = null;
        if (hub != null) {
            second = new Booking("BK" + nextBookingNo, passengerId, hub, did, "-", Booking.WAITING, -1, now(),
                    "Connecting trip: a bus is assigned when you reach " + stopName(hub));
            nextBookingNo++;
            bk.setNextLeg(second.getBookingId());
        }
        try {
            addBooking(bk);
            if (second != null) addBooking(second);
        } catch (InvalidInputException e) {
            throw new InvalidStopSelectionException(e.getMessage()); // cannot normally happen
        }
        chosen.reserveSeat();
        bk.setBookedClock(chosen.getDriveMinutes());     // start measuring the wait
        log(chosen.getPlateNumber(), "New booking " + bk.getBookingId() + ": " + stops[p].getName() + " -> "
                + stopName(legEnd) + (note.isEmpty() ? "" : " (" + note + ")")
                + (second == null ? "" : ", then " + second.getBookingId() + " to " + stops[d].getName()));
        save();
        return bk;
    }

    /**
     * Gives a bus to every connecting trip whose first leg is completed.
     * A trip stays WAITING if every bus on its route is full; it is tried again later.
     */
    public synchronized int assignWaitingLegs() {
        int assigned = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!Booking.WAITING.equals(bk.getStatus())) continue;
            Booking first = previousLeg(bk);
            if (first != null && !Booking.COMPLETED.equals(first.getStatus())) continue;
            Route[] path = new Route[1];
            try {
                LoopBus[] pick = chooseBus(bk.getPickupStopId(), bk.getDropoffStopId(), path);
                bk.setBusPlate(pick[0].getPlateNumber());
                bk.setStatus(Booking.CONFIRMED);
                bk.setEtaMinutes(etaMinutes(pick[0], path[0]));
                bk.setNote("Connecting bus" + (pick[1] != pick[0] ? " (reassigned: " + pick[1].getPlateNumber() + " is full)" : ""));
                pick[0].reserveSeat();
                bk.setBookedClock(pick[0].getDriveMinutes());
                log(pick[0].getPlateNumber(), "Connecting trip " + bk.getBookingId() + " assigned at " + stopName(bk.getPickupStopId()));
                assigned++;
            } catch (BusFullException e) {
                bk.setNote("Waiting for a free seat at " + stopName(bk.getPickupStopId()));
            }
        }
        if (assigned > 0) save();
        return assigned;
    }

    /** The path a booking's bus takes from pickup to dropoff (for the ticket). */
    public synchronized Route tripPath(Booking bk) {
        LoopBus b = findBus(bk.getBusPlate());
        ShuttleRoute line = b == null ? null : findShuttleRoute(b.getRouteCode());
        if (line == null) {      // no bus yet (connecting trip): use the first route that serves it
            String codes = routesServing(bk.getPickupStopId(), bk.getDropoffStopId());
            if (!codes.isEmpty()) line = findShuttleRoute(codes.split(",")[0].trim());
        }
        if (line == null) return shortestPath(bk.getPickupStopId(), bk.getDropoffStopId());
        return loopPath(line, bk.getPickupStopId(), bk.getDropoffStopId());
    }

    /** Only a CONFIRMED booking can be cancelled; the reserved seat is released. */
    public synchronized Booking cancelBooking(String passengerId) throws InvalidInputException {
        Booking bk = getActiveBooking(passengerId);
        if (bk == null) throw new InvalidInputException("You have no active booking to cancel.");
        if (!Booking.CONFIRMED.equals(bk.getStatus()) && !Booking.WAITING.equals(bk.getStatus()))
            throw new InvalidInputException("Booking " + bk.getBookingId() + " is already " + bk.getStatus()
                    + ". You cannot cancel after boarding.");
        boolean heldSeat = Booking.CONFIRMED.equals(bk.getStatus());
        bk.setStatus(Booking.CANCELLED);
        LoopBus b = findBus(bk.getBusPlate());
        if (b != null && heldSeat) b.releaseSeat();
        Booking next = findBooking(bk.getNextLeg());     // cancelling the first leg also cancels the connection
        if (next != null && Booking.WAITING.equals(next.getStatus())) next.setStatus(Booking.CANCELLED);
        log(bk.getBusPlate(), "Booking " + bk.getBookingId() + " cancelled");
        save();
        return bk;
    }

    /**
     * Live ETA for a booking: minutes for its bus to reach the pickup (CONFIRMED)
     * or the dropoff (BOARDED). Returns -1 if not active or not reachable.
     */
    public synchronized int liveEtaMinutes(Booking bk) {
        if (bk == null || !bk.isActive()) return -1;
        LoopBus b = findBus(bk.getBusPlate());
        if (b == null) return -1;
        String target = Booking.CONFIRMED.equals(bk.getStatus()) ? bk.getPickupStopId() : bk.getDropoffStopId();
        return etaMinutes(b, drivePath(b, target));
    }

    /** After loading: rebuild each bus's reserved seats and continue booking numbers. */
    public synchronized void recalculateReservations() {
        for (int i = 0; i < busCount; i++) buses[i].setReserved(0);
        int max = 1000;
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (Booking.CONFIRMED.equals(bk.getStatus())) {
                LoopBus b = findBus(bk.getBusPlate());
                if (b != null) b.reserveSeat();
            }
            if (bk.getNumber() > max) max = bk.getNumber();
        }
        nextBookingNo = max + 1;
    }

    // =====================================================================
    // Driver queue (dynamic skip-stop routing)
    // =====================================================================

    /**
     * Builds the driver's plan as String[][] rows of
     * {stopId, stopName, action, pickups, dropoffs}
     * where action is STOP, SKIP or SKIP_FULL.
     * The bus follows its loop direction in order from its current stop.
     * Stops with pickups or drop-offs are STOP; stops with no demand are SKIP;
     * pickups the bus cannot take because it is physically full are SKIP_FULL.
     */
    public synchronized String[][] getDriverQueue(String plate) {
        LoopBus bus = findBus(plate);
        if (bus == null) return new String[0][];
        ShuttleRoute line = findShuttleRoute(bus.getRouteCode());
        if (line == null) return new String[0][];
        int len = line.getStopCount();
        int pos = line.indexOf(bus.getCurrentStopId());

        // this bus's active bookings
        int[] idx = new int[bookingCount];
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].isActive() && bookings[i].getBusPlate().equalsIgnoreCase(plate)) {
                idx[n] = i;
                n++;
            }
        }
        boolean[] onBus = new boolean[n];
        boolean[] done = new boolean[n];
        boolean[] gaveUp = new boolean[n];
        String[] pick = new String[n];
        String[] drop = new String[n];
        for (int k = 0; k < n; k++) {
            Booking bk = bookings[idx[k]];
            onBus[k] = Booking.BOARDED.equals(bk.getStatus());
            pick[k] = bk.getPickupStopId();
            drop[k] = bk.getDropoffStopId();
            // a stop that is not on this route can never be served
            if (!line.serves(onBus[k] ? drop[k] : pick[k]) || !line.serves(drop[k])) gaveUp[k] = true;
        }

        String[][] rows = new String[(len * 2 + 2) * (stopCount + 1) + 4][];
        int rowCount = 0;
        int load = bus.getOnboard();
        // stops with demand are visited in route order; the stops passed between two of them are the
        // route's own stops, except on the way to the next stop when the driver took a shortcut
        String prev = bus.getCurrentStopId();
        boolean firstSegment = true;
        String[] pending = new String[len * 2 + 2];
        int pendingCount = 0;

        for (int step = 0; step <= len * 2; step++) {
            boolean remaining = false;
            for (int k = 0; k < n; k++) if (!done[k] && !gaveUp[k]) remaining = true;
            if (!remaining) break;

            String sid;
            if (pos < 0) sid = line.getStopId(step % len);           // joining the route at its first stop
            else sid = line.getStopId((pos + step) % len);           // step 0 = the stop the bus is at now
            boolean demand = false;
            for (int k = 0; k < n; k++) {
                if (done[k] || gaveUp[k]) continue;
                if ((onBus[k] && drop[k].equalsIgnoreCase(sid)) || (!onBus[k] && pick[k].equalsIgnoreCase(sid))) demand = true;
            }
            BusStop s = findStop(sid);
            if (!demand) {
                if (step > 0 || pos < 0) pending[pendingCount++] = sid;   // a route stop with no demand
                continue;
            }
            // the stops passed on the way to this stop (SKIP)
            if (firstSegment && shortcutMode && sid.equals(bus.getShortcutTo())) {
                Route way = shortestPath(prev, sid);                     // Dijkstra over every road
                if (way != null) {
                    for (int j = 1; j < way.getLength() - 1; j++) {
                        BusStop ps = stops[way.getStopIndex(j)];
                        rows[rowCount++] = new String[] { ps.getStopId(), ps.getName(), "SKIP", "0", "0" };
                    }
                }
            } else {
                for (int j = 0; j < pendingCount; j++) {
                    BusStop ps = findStop(pending[j]);
                    rows[rowCount++] = new String[] { ps.getStopId(), ps.getName(), "SKIP", "0", "0" };
                }
            }
            pendingCount = 0;
            prev = sid;
            firstSegment = false;
            // drop off first, then pick up while there is room
            int drops = 0;
            for (int k = 0; k < n; k++) {
                if (!done[k] && !gaveUp[k] && onBus[k] && drop[k].equalsIgnoreCase(sid)) {
                    done[k] = true;
                    drops++;
                    load--;
                }
            }
            int picks = 0;
            int waiting = 0;
            for (int k = 0; k < n; k++) {
                if (!done[k] && !onBus[k] && !gaveUp[k] && pick[k].equalsIgnoreCase(sid)) {
                    waiting++;
                    if (load < bus.getCapacity()) {
                        onBus[k] = true;
                        load++;
                        picks++;
                    } else {
                        gaveUp[k] = true;
                    }
                }
            }
            String action = (drops > 0 || picks > 0) ? "STOP" : "SKIP_FULL";
            rows[rowCount++] = new String[] { s.getStopId(), s.getName(), action,
                    String.valueOf(action.equals("STOP") ? picks : waiting), String.valueOf(drops) };
        }

        String[][] result = new String[rowCount][];
        for (int i = 0; i < rowCount; i++) result[i] = rows[i];
        return result;
    }

    /**
     * Move the bus to the first STOP in its queue, count the stops passed as
     * skipped, drop off BOARDED passengers and board CONFIRMED passengers.
     */
    public synchronized String driveToNextStop(String plate) throws InvalidInputException {
        LoopBus bus = findBus(plate);
        if (bus == null) throw new InvalidInputException("Bus " + plate + " not found.");
        if (!bus.isActive()) throw new InvalidInputException("Bus " + plate + " is out of service.");

        String[][] queue = getDriverQueue(plate);
        int target = -1;
        int queueSkips = 0;
        for (int i = 0; i < queue.length; i++) {
            if (queue[i][2].equals("STOP")) {
                target = findStopIndex(queue[i][0]);
                break;
            }
            queueSkips++;
        }
        if (target == -1)
            return "No required stops. Wait at " + stopName(bus.getCurrentStopId()) + " for new bookings.";
        String targetId = stops[target].getStopId();

        // Compare the official route with the road actually driven from the last stop served:
        // every route stop passed without stopping is skipped, and a shortcut saves distance.
        String from = bus.getSegmentFrom() != null ? bus.getSegmentFrom() : bus.getCurrentStopId();
        ShuttleRoute line = findShuttleRoute(bus.getRouteCode());
        Route routeWay = line == null ? null : loopPath(line, from, targetId);
        int skipped = routeWay != null ? routeWay.getStopsPassed() : queueSkips;
        double saved = 0;
        boolean tookShortcut = shortcutMode && targetId.equals(bus.getShortcutTo());
        if (tookShortcut) {
            Route along = busPath(bus, targetId);
            Route shortWay = shortestPath(bus.getCurrentStopId(), targetId);
            if (along != null && shortWay != null && shortWay.getTotalKm() < along.getTotalKm())
                saved = along.getTotalKm() - shortWay.getTotalKm();
        }
        stopsSkipped += skipped;
        kmSaved += saved;
        // driving clock: the road actually driven since the last stop served, plus one stop's dwell time
        double drivenKm = routeWay == null ? 0 : routeWay.getTotalKm();
        if (tookShortcut && line != null) {
            Route before = loopPath(line, from, bus.getCurrentStopId());
            Route shortWay = shortestPath(bus.getCurrentStopId(), targetId);
            drivenKm = (before == null ? 0 : before.getTotalKm()) + (shortWay == null ? 0 : shortWay.getTotalKm());
        }
        bus.addDriveMinutes(drivenKm / bus.getSpeedKmh() * 60.0 + bus.getMinutesPerStop());
        bus.setCurrentStopId(targetId);
        bus.setSegmentFrom(targetId);           // the next part of the drive starts here
        bus.setShortcutTo(null);                // an advisory is only for one stretch
        bus.setDeclinedTo(null);

        int dropped = 0;
        int boarded = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!bk.getBusPlate().equalsIgnoreCase(plate)) continue;
            if (Booking.BOARDED.equals(bk.getStatus()) && bk.getDropoffStopId().equals(targetId)) {
                bk.setStatus(Booking.COMPLETED);
                bus.dropOne();
                tripsCompleted++;
                dropped++;
                if (bk.getBoardedClock() >= 0 && line != null) {
                    rideTotal += bus.getDriveMinutes() - bk.getBoardedClock();
                    // the same ride on a fixed route: drive along the loop and stop at every stop
                    fixedRideTotal += etaMinutes(bus, loopPath(line, bk.getPickupStopId(), bk.getDropoffStopId()));
                    rideCount++;
                }
            }
        }
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!bk.getBusPlate().equalsIgnoreCase(plate)) continue;
            if (Booking.CONFIRMED.equals(bk.getStatus()) && bk.getPickupStopId().equals(targetId)
                    && bus.getOnboard() < bus.getCapacity()) {
                bk.setStatus(Booking.BOARDED);
                bus.boardOne();
                boarded++;
                if (bk.getBookedClock() >= 0) {
                    waitTotal += Math.max(0, bus.getDriveMinutes() - bus.getMinutesPerStop() - bk.getBookedClock());
                    waitCount++;
                }
                bk.setBoardedClock(bus.getDriveMinutes());
            }
        }
        String msg = "Arrived at " + stops[target].getName() + ". Skipped " + skipped + " stop(s)"
                + (tookShortcut ? String.format(", shortcut saved %.1f km", saved) : "")
                + ". Dropped off " + dropped + ", boarded " + boarded + ".";
        log(plate, msg);
        assignWaitingLegs();
        save();
        return msg;
    }

    /**
     * Live GPS from the driver's phone. The position is shown on the map. If the
     * bus is within 50 m of its next required STOP, it arrives automatically.
     * Returns the arrival message, or null if it did not arrive.
     */
    public synchronized String updateGps(String plate, double lat, double lon) throws InvalidInputException {
        LoopBus bus = findBus(plate);
        if (bus == null) throw new InvalidInputException("Bus " + plate + " not found.");
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) throw new InvalidInputException("Invalid GPS position.");
        bus.setGps(lat, lon, System.currentTimeMillis());
        if (!bus.isActive()) return null;

        String[][] queue = getDriverQueue(plate);
        for (int i = 0; i < queue.length; i++) {
            if (queue[i][2].equals("STOP")) {
                BusStop s = findStop(queue[i][0]);
                if (metresBetween(lat, lon, s.getLatitude(), s.getLongitude()) <= GPS_ARRIVE_METRES) {
                    return "[GPS] " + driveToNextStop(plate);
                }
                return null;
            }
        }
        return null;
    }

    /** Haversine distance in metres. */
    public static double metresBetween(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Index of the stop closest to a GPS position (for "use my location"). */
    public synchronized int nearestStopIndex(double lat, double lon) {
        int best = -1;
        double bestM = Double.MAX_VALUE;
        for (int i = 0; i < stopCount; i++) {
            double m = metresBetween(lat, lon, stops[i].getLatitude(), stops[i].getLongitude());
            if (m < bestM) { bestM = m; best = i; }
        }
        return best;
    }

    // =====================================================================
    // Simulation mode (for demos: buses drive by themselves)
    // =====================================================================

    /**
     * One simulation tick. Simulated riders (passengers whose matric number is
     * SIMULATED) sometimes book a random trip, then every active bus without
     * live GPS moves one stop along its queue: a SKIP stop is passed and
     * counted, a STOP is served with driveToNextStop(). Buses with no demand wait.
     */
    public synchronized void simulateStep() {
        if (!simulationMode) return;
        // 1. random demand
        if (Math.random() < 0.45) {
            StudentUser rider = randomSimRider();
            if (rider != null && routeCount > 0) {
                ShuttleRoute line = routes[(int) (Math.random() * routeCount)];
                int a = (int) (Math.random() * line.getStopCount());
                int b = (int) (Math.random() * line.getStopCount());
                if (a > b) { int swap = a; a = b; b = swap; }   // ride forwards along one trip
                if (a != b) {
                    try {
                        bookRide(rider.getUserId(), line.getStopId(a), line.getStopId(b));
                    } catch (Exception e) {
                        // full bus, outside service hours, ...: simply no booking this tick
                    }
                }
            }
        }
        // 2. every bus moves one stop
        for (int i = 0; i < busCount; i++) {
            LoopBus bus = buses[i];
            if (!bus.isActive() || bus.isGpsLive()) continue;
            String[][] queue = getDriverQueue(bus.getPlateNumber());
            if (queue.length == 0) continue;                 // no demand: the bus waits
            try {
                if (shortcutOffer(bus) != null) {
                    bus.setShortcutTo(nextRequiredStop(bus.getPlateNumber()));   // simulated drivers take every shortcut
                    driveToNextStop(bus.getPlateNumber());
                } else if (queue[0][2].equals("STOP") || bus.getShortcutTo() != null) {
                    driveToNextStop(bus.getPlateNumber());
                } else {
                    if (bus.getSegmentFrom() == null) bus.setSegmentFrom(bus.getCurrentStopId());
                    bus.setCurrentStopId(queue[0][0]);        // pass a route stop with no demand
                }
            } catch (InvalidInputException e) {
                // bus went out of service meanwhile
            }
        }
        assignWaitingLegs();
        save();
    }

    /** A random simulated rider with no open trip, or null. */
    private StudentUser randomSimRider() {
        StudentUser[] riders = new StudentUser[userCount];
        int n = 0;
        for (int i = 0; i < userCount; i++) {
            if (users[i] instanceof StudentUser && ((StudentUser) users[i]).getMatricNo().equals("SIMULATED")
                    && getActiveBooking(users[i].getUserId()) == null) {
                riders[n++] = (StudentUser) users[i];
            }
        }
        return n == 0 ? null : riders[(int) (Math.random() * n)];
    }

    // =====================================================================
    // Trip log and counters
    // =====================================================================

    private void log(String plate, String message) {
        String line = now().substring(11) + " [" + plate + "] " + message;
        if (logCount == tripLog.length) {
            for (int i = 0; i < logCount - 1; i++) tripLog[i] = tripLog[i + 1];
            logCount--;
        }
        tripLog[logCount] = line;
        logCount++;
    }

    /** Latest log lines (newest first) for one bus, or for all buses when plate is null. */
    public synchronized String[] getTripLog(String plate, int max) {
        String[] temp = new String[max];
        int n = 0;
        for (int i = logCount - 1; i >= 0 && n < max; i--) {
            if (plate == null || tripLog[i].contains("[" + plate + "]")) {
                temp[n] = tripLog[i];
                n++;
            }
        }
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = temp[i];
        return result;
    }

    public synchronized int getStopsSkipped() { return stopsSkipped; }
    public synchronized double getKmSaved() { return kmSaved; }

    /** Average minutes from booking to boarding, or -1 when no passenger has boarded yet. */
    public synchronized double getAverageWait() { return waitCount == 0 ? -1 : waitTotal / waitCount; }
    /** Average minutes from boarding to drop-off, or -1 when no trip is finished yet. */
    public synchronized double getAverageRide() { return rideCount == 0 ? -1 : rideTotal / rideCount; }
    /** Average minutes the same finished rides would take on a bus that stops at every stop, or -1. */
    public synchronized double getAverageFixedRide() { return rideCount == 0 ? -1 : fixedRideTotal / rideCount; }
    public synchronized int getWaitCount() { return waitCount; }
    public synchronized int getRideCount() { return rideCount; }

    /** For FileManager: {waitTotal, waitCount, rideTotal, fixedRideTotal, rideCount}. */
    public synchronized double[] getTimeStats() {
        return new double[] { waitTotal, waitCount, rideTotal, fixedRideTotal, rideCount };
    }

    public synchronized void setTimeStats(double waitTotal, int waitCount, double rideTotal, double fixedRideTotal, int rideCount) {
        this.waitTotal = waitTotal;
        this.waitCount = waitCount;
        this.rideTotal = rideTotal;
        this.fixedRideTotal = fixedRideTotal;
        this.rideCount = rideCount;
    }
    public synchronized void setKmSaved(double km) { kmSaved = km; }

    /** Estimated diesel saved: skipped stops plus kilometres saved by shortcuts. */
    public synchronized double getFuelSaved() {
        return stopsSkipped * FUEL_PER_SKIP_LITRES + kmSaved * FUEL_PER_KM_LITRES;
    }
    public synchronized int getTripsCompleted() { return tripsCompleted; }
    public synchronized void setStats(int stopsSkipped, int tripsCompleted) {
        this.stopsSkipped = stopsSkipped;
        this.tripsCompleted = tripsCompleted;
    }

    /** Number of CONFIRMED pickups waiting at a stop. */
    public synchronized int waitingAt(String stopId) {
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            if (Booking.CONFIRMED.equals(bookings[i].getStatus()) && bookings[i].getPickupStopId().equalsIgnoreCase(stopId)) n++;
        }
        return n;
    }

    public synchronized int countBookings(String status) {
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].getStatus().equals(status)) n++;
        }
        return n;
    }

    // =====================================================================
    // Route efficiency report
    // =====================================================================

    public synchronized String buildReport() {
        double fuel = getFuelSaved();
        double co2 = fuel * CO2_PER_LITRE_KG;
        StringBuilder sb = new StringBuilder();
        sb.append("NEXTSTOP - ROUTE EFFICIENCY REPORT\n");
        sb.append("Generated: ").append(now()).append("\n");
        sb.append("==========================================\n\n");
        sb.append("BOOKINGS\n");
        sb.append("  Total bookings:   ").append(bookingCount).append("\n");
        sb.append("  Confirmed:        ").append(countBookings(Booking.CONFIRMED)).append("\n");
        sb.append("  Boarded:          ").append(countBookings(Booking.BOARDED)).append("\n");
        sb.append("  Completed:        ").append(countBookings(Booking.COMPLETED)).append("\n");
        sb.append("  Cancelled:        ").append(countBookings(Booking.CANCELLED)).append("\n");
        sb.append("  Waiting to change bus: ").append(countBookings(Booking.WAITING)).append("\n");
        sb.append("  No-shows:         ").append(countBookings(Booking.NO_SHOW)).append("\n\n");
        sb.append("EFFICIENCY\n");
        sb.append("  Trips completed:  ").append(tripsCompleted).append("\n");
        sb.append("  Stops skipped by dynamic routing: ").append(stopsSkipped).append("\n");
        sb.append("  Shortcut advisories: ").append(shortcutMode ? "ON" : "OFF")
          .append(" (offered when a shortcut saves at least 1 km, 0.5 km for express buses)\n");
        sb.append(String.format("  Distance saved by shortcuts: %.2f km%n", kmSaved));
        sb.append(String.format("  Estimated fuel saved: %.2f L (%.2f L per skipped stop + %.2f L per km saved)%n", fuel,
                FUEL_PER_SKIP_LITRES, FUEL_PER_KM_LITRES));
        sb.append(String.format("  Estimated CO2 avoided: %.2f kg (%.2f kg per litre of diesel)%n%n", co2, CO2_PER_LITRE_KG));
        sb.append("PASSENGER TIME (measured on the buses' driving clocks)\n");
        if (waitCount == 0) {
            sb.append("  No passenger has boarded yet.\n\n");
        } else {
            sb.append(String.format("  Average wait (booking to boarding): %.1f min over %d trips%n", getAverageWait(), waitCount));
            sb.append(String.format("  Fixed 30-min timetable, same campus: %.1f min on average (half the interval)%n", FIXED_SCHEDULE_WAIT));
            if (rideCount > 0) {
                sb.append(String.format("  Average ride: %.1f min (the same rides stopping at every stop: %.1f min)%n",
                        getAverageRide(), getAverageFixedRide()));
            }
            sb.append("\n");
        }
        sb.append("FLEET\n");
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            sb.append(String.format("  %-10s route %-3s %-15s at %-28s on board %2d, reserved %2d, capacity %2d, load %3d%%%n",
                    b.getPlateNumber(), b.getRouteCode(), b.getStatus(), stopName(b.getCurrentStopId()), b.getOnboard(), b.getReserved(),
                    b.getCapacity(), b.getLoadPercent()));
        }
        sb.append("\nWAITING PASSENGERS PER STOP\n");
        int total = 0;
        for (int i = 0; i < stopCount; i++) {
            int w = waitingAt(stops[i].getStopId());
            if (w > 0) {
                sb.append(String.format("  %-34s %d%n", stops[i].getName(), w));
                total += w;
            }
        }
        if (total == 0) sb.append("  No passengers waiting.\n");
        return sb.toString();
    }

    // =====================================================================
    // Live data text for the AI prompts
    // =====================================================================

    public synchronized String describeStops() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stopCount; i++) {
            sb.append(stops[i].getStopId()).append(" ").append(stops[i].getName());
            int w = waitingAt(stops[i].getStopId());
            if (w > 0) sb.append(" (").append(w).append(" waiting)");
            sb.append("\n");
        }
        return sb.toString();
    }

    public synchronized String describeRoutes() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < routeCount; i++) {
            ShuttleRoute r = routes[i];
            sb.append(r.getCode()).append(" (").append(loopInfo(r)).append("): ");
            for (int j = 0; j < r.getStopCount(); j++) sb.append(j > 0 ? " -> " : "").append(stopName(r.getStopId(j)));
            sb.append(" -> and round again\n");
        }
        sb.append("Service today: ").append(serviceStatus()[1]);
        String fri = fridayReminder();
        if (fri != null) sb.append(" ").append(fri);
        sb.append(" Buses circulate continuously 7:30 AM - 10:00 PM, Monday to Friday, no timetable.\n");
        return sb.toString();
    }

    public synchronized String describeFleet() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            sb.append(b.getPlateNumber()).append(" (route ").append(b.getRouteCode()).append("): ").append(b.getStatus()).append(", at ")
              .append(stopName(b.getCurrentStopId())).append(", ").append(b.getOnboard()).append(" on board, ")
              .append(b.getReserved()).append(" reserved, ").append(b.getFreeSeats()).append(" free of ")
              .append(b.getCapacity()).append("\n");
        }
        return sb.toString();
    }

    public synchronized String describeBooking(Booking bk) {
        if (bk == null) return "No active booking.";
        return "Booking " + bk.getBookingId() + " is " + bk.getStatus() + " on bus " + bk.getBusPlate() + " from "
                + stopName(bk.getPickupStopId()) + " to " + stopName(bk.getDropoffStopId())
                + (bk.isActive() ? ", ETA about " + liveEtaMinutes(bk) + " min" : "")
                + (bk.getNote().isEmpty() ? "" : " (" + bk.getNote() + ")") + ".";
    }

    /** The active bus with the most free seats, or null. */
    public synchronized LoopBus busWithMostFreeSeats() {
        LoopBus best = null;
        for (int i = 0; i < busCount; i++) {
            if (buses[i].isActive() && (best == null || buses[i].getFreeSeats() > best.getFreeSeats())) best = buses[i];
        }
        return best;
    }
}
