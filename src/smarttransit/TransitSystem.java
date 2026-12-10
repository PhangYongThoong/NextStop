package smarttransit;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The hub of NextStop. It stores every object in plain arrays with an
 * int counter (no Java Collections), keeps the road network in a 2D distance
 * array and implements all business rules.
 *
 * The web server (the NextStop website) calls these methods, so every rule is
 * in Java and the browser only displays the replies. Every public method is synchronized
 * because the web server's threads and the 5-second simulation ticker can call
 * the system at the same time.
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

    /**
     * ETA for one bus: driving time at that bus's own speed, plus its time per stop (StandardLoopBus /
     * ExpressLoopBus) only for the stops on the way where it really stops (someone boards or gets off).
     * Empty stops are skipped, so they cost no time.
     */
    public synchronized int etaMinutes(LoopBus b, Route route) {
        if (route == null) return -1;
        if (b == null) return etaMinutes(route);
        int stopsMade = 0;
        for (int i = 1; i < route.getLength() - 1; i++) {
            if (busStopsAt(b, stops[route.getStopIndex(i)].getStopId())) stopsMade++;
        }
        return (int) Math.ceil(route.getTotalKm() / b.getSpeedKmh() * 60.0 + stopsMade * b.getMinutesPerStop());
    }

    /** True if the bus has to stop at this stop: a booked pickup waiting there or a rider getting off. */
    private boolean busStopsAt(LoopBus b, String stopId) {
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!bk.getBusPlate().equalsIgnoreCase(b.getPlateNumber())) continue;
            if (Booking.CONFIRMED.equals(bk.getStatus()) && bk.getPickupStopId().equals(stopId)) return true;
            if (Booking.BOARDED.equals(bk.getStatus()) && bk.getDropoffStopId().equals(stopId)) return true;
        }
        return false;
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
        if (checkingDropAt(b, next) != null) return null;   // first find out if the unconfirmed rider is on board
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
        // Each row: {loop, stops on the ride, wait, free seats, ride min, arrival min, plate, recommended 1/0}
        int[][] t = tripTimes(pickupId, dropoffId);
        int best = pickBus(t, true);                     // the same bus a booking would get
        String[][] rows = new String[routeCount][];
        int n = 0;
        for (int i = 0; i < routeCount; i++) {
            ShuttleRoute r = routes[i];
            if (!r.servesTrip(pickupId, dropoffId)) continue;
            int len = r.getStopCount();
            int hops = (r.indexOf(dropoffId) - r.indexOf(pickupId) + len) % len;   // loop stops on the ride
            // this loop's bus: the recommended one if it is on this loop, otherwise this loop's own best
            int k = -1;
            if (best >= 0 && buses[best].getRouteCode().equalsIgnoreCase(r.getCode())) k = best;
            else {
                int[][] mine = new int[busCount][];
                for (int j = 0; j < busCount; j++)
                    if (t[j] != null && buses[j].getRouteCode().equalsIgnoreCase(r.getCode())) mine[j] = t[j];
                k = pickBus(mine, true);
                if (k < 0) k = pickBus(mine, false);
            }
            rows[n++] = new String[] { r.getCode(), String.valueOf(hops),
                    String.valueOf(k < 0 ? -1 : t[k][0]), String.valueOf(k < 0 ? -1 : buses[k].getFreeSeats()),
                    String.valueOf(k < 0 ? -1 : t[k][1]), String.valueOf(k < 0 ? -1 : t[k][2]),
                    k < 0 ? "" : buses[k].getPlateNumber(), k >= 0 && k == best ? "1" : "0" };
        }
        // recommended first, then the earliest arrival (insertion sort on plain arrays)
        for (int i = 1; i < n; i++) {
            String[] row = rows[i];
            int j = i - 1;
            while (j >= 0 && optionAfter(rows[j], row)) { rows[j + 1] = rows[j]; j--; }
            rows[j + 1] = row;
        }
        String[][] result = new String[n][];
        for (int i = 0; i < n; i++) result[i] = rows[i];
        return result;
    }

    /** True if option a should be listed after option b. */
    private boolean optionAfter(String[] a, String[] b) {
        if (!a[7].equals(b[7])) return b[7].equals("1");
        int ta = Integer.parseInt(a[5]), tb = Integer.parseInt(b[5]);
        if (ta < 0) return tb >= 0;
        return tb >= 0 && ta > tb;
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
        // Cross-check: the bus's on-board number is the tally of boardings and drop-offs since the last
        // camera reading. If the camera sees a different number, something happened that the bookings
        // do not explain (riders without a booking, or booked riders who got off early / were not seen).
        int tally = b.getOnboard();
        b.setCctvCheck(total, tally, now().substring(11, 16));
        startBoardingCheck(b, tally - total);
        b.setOnboard(total);
        log(b.getPlateNumber(), "CCTV count set to " + total + " (" + seated + " seated, " + standing + " standing)"
                + cctvCheckText(b));
        assignWaitingLegs();
        save();
    }

    /** A CCTV count differing from the tally by at least this many people is flagged (small gaps = camera error). */
    public static final int CCTV_TOLERANCE = 3;

    /** True when the bus's last camera count did not match its boarding tally. */
    public synchronized boolean cctvMismatch(LoopBus b) {
        return b.getCctvCount() >= 0 && Math.abs(b.getCctvDifference()) >= CCTV_TOLERANCE;
    }

    /** "" when the last check matched, otherwise a warning for the log, report and screens. */
    public synchronized String cctvCheckText(LoopBus b) {
        if (!cctvMismatch(b)) return "";
        int d = b.getCctvDifference();
        if (d > 0) return ". Check: camera sees " + d + " more than the boarding tally (" + b.getTallyCount()
                + ") - riders without a booking?";
        return ". Check: camera sees " + (-d) + " fewer than the boarding tally (" + b.getTallyCount()
                + ") - someone got off without the app, or is hidden from the camera?";
    }

    // =====================================================================
    // Boarding check: check-in, bus code, camera count (business rules 23-24)
    // =====================================================================

    public static final int CHECKIN_RADIUS_M = 50;     // phone this close to the stop = checked in automatically
    public static final int TAP_RADIUS_M = 80;         // "I'm on the bus" with location must be this close
    public static final long ASK_MILLIS = 30000;       // passengers get 30 seconds to answer

    /** The bus's 4-digit code (made on first use, then new at every stop). */
    public synchronized String busCode(LoopBus b) {
        if (b.getBusCode().isEmpty()) b.setBusCode(newBusCode());
        return b.getBusCode();
    }

    /** A random 4-digit code that no other bus has now, so a code always tells which bus it is. */
    private String newBusCode() {
        while (true) {
            String code = String.valueOf(1000 + (int) (Math.random() * 9000));
            boolean used = false;
            for (int i = 0; i < busCount; i++) if (code.equals(buses[i].getBusCode())) used = true;
            if (!used) return code;
        }
    }

    /** The active bus showing this code on the driver's screen, or null. */
    public synchronized LoopBus findBusByCode(String code) {
        String c = code == null ? "" : clean(code);
        if (c.isEmpty()) return null;
        for (int i = 0; i < busCount; i++) {
            if (buses[i].isActive() && c.equals(busCode(buses[i]))) return buses[i];
        }
        return null;
    }

    // =====================================================================
    // Wrong bus (business rule 25)
    // =====================================================================

    /**
     * "Not your bus": while a booking waits for its bus, another active bus that is at the pickup now
     * (and the booked bus is not), or null. The website warns the passenger not to get on it.
     */
    public synchronized LoopBus otherBusAtPickup(Booking bk) {
        if (bk == null || !Booking.CONFIRMED.equals(bk.getStatus())) return null;
        LoopBus mine = findBus(bk.getBusPlate());
        if (mine != null && mine.getCurrentStopId().equals(bk.getPickupStopId())) return null;
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (b.isActive() && b != mine && b.getCurrentStopId().equals(bk.getPickupStopId())) return b;
        }
        return null;
    }

    /**
     * The passenger got on a different bus. They give the code on that bus's driver screen (or choose its
     * plate when they cannot see the screen). The old booking is cancelled (its seat is freed, or its
     * on-board count corrected), and a BOARDED booking on the bus they are really on keeps the same
     * drop-off, so that bus stops there and no skip or shortcut misses it. With the code they count as
     * checked in; with only a plate the camera check still covers them.
     */
    public synchronized Booking switchBus(String passengerId, String code, String plate)
            throws InvalidInputException, InvalidStopSelectionException {
        Booking old = getActiveBooking(passengerId);
        if (old == null || (!Booking.CONFIRMED.equals(old.getStatus()) && !Booking.BOARDED.equals(old.getStatus())))
            throw new InvalidInputException("You have no booking to move to another bus.");
        boolean byCode = code != null && !clean(code).isEmpty();
        LoopBus bus = byCode ? findBusByCode(code) : findBus(plate);
        if (bus == null || !bus.isActive())
            throw new InvalidInputException(byCode ? "No bus shows this code. Check the 4-digit code on the driver's screen."
                    : "Please choose the bus you are on.");
        if (bus.getPlateNumber().equalsIgnoreCase(old.getBusPlate()))
            throw new InvalidInputException("That is your booked bus (" + bus.getPlateNumber() + "). No change is needed.");
        String drop = old.getDropoffStopId();
        if (drop.equals(bus.getCurrentStopId()))
            throw new InvalidStopSelectionException("This bus is at " + stopName(drop) + " now. You can get off here.");
        // cancel the old booking
        LoopBus oldBus = findBus(old.getBusPlate());
        if (oldBus != null) {
            if (Booking.CONFIRMED.equals(old.getStatus())) oldBus.releaseSeat();
            else oldBus.dropOne();                     // boarded automatically, but they were not on it
        }
        old.setStatus(Booking.CANCELLED);
        old.clearAsk();
        old.setNote("Moved to " + bus.getPlateNumber() + " (got on a different bus)");
        Booking next = findBooking(old.getNextLeg());
        if (next != null && Booking.WAITING.equals(next.getStatus())) next.setStatus(Booking.CANCELLED);
        // a boarded booking on the bus they are on
        Booking bk = new Booking("BK" + nextBookingNo, passengerId, bus.getCurrentStopId(), drop, bus.getPlateNumber(),
                Booking.BOARDED, etaMinutes(bus, busPath(bus, drop)), now(), "Switched from " + old.getBusPlate());
        nextBookingNo++;
        try {
            addBooking(bk);
        } catch (InvalidInputException e) {
            throw new InvalidStopSelectionException(e.getMessage()); // cannot normally happen
        }
        bus.setOnboard(Math.min(bus.getOnboard() + 1, bus.getCapacity()));
        bk.setBoardedClock(bus.getDriveMinutes());
        if (byCode) bk.setCheckIn("CODE");
        log(bus.getPlateNumber(), "Got on the wrong bus: " + old.getBookingId() + " on " + old.getBusPlate()
                + " moved here as " + bk.getBookingId() + ", gets off at " + stopName(drop));
        assignWaitingLegs();
        save();
        return bk;
    }

    /**
     * After a switch: is it faster to get off at this bus's next stop and take another bus?
     * Returns {minutes on this bus, next stop ID, minutes via the next stop, loop of the other bus}
     * when that saves at least WAIT_SAVING_MIN minutes, otherwise {minutes on this bus} only.
     */
    public synchronized String[] switchAdvice(Booking bk) {
        LoopBus bus = bk == null ? null : findBus(bk.getBusPlate());
        if (bus == null) return new String[0];
        String drop = bk.getDropoffStopId();
        int stay = etaMinutes(bus, busPath(bus, drop));
        String[] ahead = dropoffChoices(bus.getPlateNumber());
        if (ahead.length == 0 || ahead[0].equals(drop)) return new String[] { String.valueOf(stay) };
        String next = ahead[0];
        int toNext = etaMinutes(bus, busPath(bus, next));
        int best = -1;
        String bestLine = "";
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (b == bus || !b.isActive() || b.isFull()) continue;
            ShuttleRoute line = findShuttleRoute(b.getRouteCode());
            if (line == null || !line.servesTrip(next, drop)) continue;
            int wait = etaMinutes(b, busPath(b, next));
            if (wait < toNext + 1) continue;           // it would leave before the passenger gets there
            int total = wait + etaMinutes(b, loopPath(line, next, drop));
            if (best < 0 || total < best) { best = total; bestLine = b.getRouteCode(); }
        }
        if (best < 0 || best > stay - WAIT_SAVING_MIN) return new String[] { String.valueOf(stay) };
        return new String[] { String.valueOf(stay), next, String.valueOf(best), bestLine };
    }

    /** "I'll get off at the next stop": the boarded booking now ends there, so the bus stops for them. */
    public synchronized Booking getOffAt(String passengerId, String stopId) throws InvalidInputException {
        Booking bk = getActiveBooking(passengerId);
        if (bk == null || !Booking.BOARDED.equals(bk.getStatus()))
            throw new InvalidInputException("You are not on a bus.");
        String[] ahead = dropoffChoices(bk.getBusPlate());
        boolean onTheWay = false;
        for (int i = 0; i < ahead.length; i++) if (ahead[i].equals(stopId)) onTheWay = true;
        if (!onTheWay) throw new InvalidInputException("Your bus does not stop at " + stopName(stopId) + " next.");
        bk.setDropoffStopId(stopId);
        bk.setNote("Gets off at " + stopName(stopId) + " to change buses");
        log(bk.getBusPlate(), bk.getBookingId() + " now gets off at " + stopName(stopId) + " to change buses");
        save();
        return bk;
    }

    /** Riders who boarded at the stop the bus is at now. */
    public synchronized Booking[] boardedHere(LoopBus b) {
        return bookingsAt(b.getPlateNumber(), Booking.BOARDED, b.getCurrentStopId(), true);
    }

    /** True while a passenger can check in: on the bus at their pickup stop, or asked by the system. */
    private boolean canCheckIn(Booking bk, LoopBus bus) {
        if (bk == null || bus == null || !Booking.BOARDED.equals(bk.getStatus())) return false;
        return bk.getPickupStopId().equalsIgnoreCase(bus.getCurrentStopId()) || "BOARD".equals(bk.getAskType());
    }

    /**
     * The passenger's phone reports its location while they could check in: within
     * CHECKIN_RADIUS_M of the pickup they are checked in automatically; otherwise the
     * distance is kept so the driver can see it. Returns the booking (or null).
     */
    public synchronized Booking reportPresence(String passengerId, double lat, double lon) {
        Booking bk = getActiveBooking(passengerId);
        LoopBus bus = bk == null ? null : findBus(bk.getBusPlate());
        if (!canCheckIn(bk, bus) || bk.isCheckedIn()) return bk;
        BusStop stop = findStop(bk.getPickupStopId());
        int d = (int) Math.round(metresBetween(lat, lon, stop.getLatitude(), stop.getLongitude()));
        bk.setDistanceMetres(d);
        if (d <= CHECKIN_RADIUS_M) checkInDone(bk, bus, "LOCATION");
        return bk;
    }

    /**
     * "I'm on the bus". With a location the phone must be near the pickup; without a location
     * the passenger types the 4-digit code shown on the driver's screen.
     */
    public synchronized Booking checkIn(String passengerId, String latText, String lonText, String code)
            throws InvalidInputException {
        Booking bk = getActiveBooking(passengerId);
        LoopBus bus = bk == null ? null : findBus(bk.getBusPlate());
        if (!canCheckIn(bk, bus))
            throw new InvalidInputException("You can check in when your bus is at your pickup stop.");
        if (bk.isCheckedIn()) return bk;
        if (latText != null && !latText.isEmpty() && lonText != null && !lonText.isEmpty()) {
            double lat, lon;
            try {
                lat = Double.parseDouble(latText);
                lon = Double.parseDouble(lonText);
            } catch (NumberFormatException e) {
                throw new InvalidInputException("Invalid location.");
            }
            BusStop stop = findStop(bk.getPickupStopId());
            int d = (int) Math.round(metresBetween(lat, lon, stop.getLatitude(), stop.getLongitude()));
            bk.setDistanceMetres(d);
            if (d > TAP_RADIUS_M)
                throw new InvalidInputException("You seem to be " + d + " m from " + stop.getName() + ". Please go to the stop first.");
            checkInDone(bk, bus, "LOCATION");
        } else {
            if (code == null || !clean(code).equals(busCode(bus)))
                throw new InvalidInputException("Wrong bus code. Use the 4-digit code shown on the driver's screen.");
            checkInDone(bk, bus, "CODE");
        }
        return bk;
    }

    private void checkInDone(Booking bk, LoopBus bus, String how) {
        bk.setCheckIn(how);
        bk.clearAsk();
        bk.setUnconfirmed(false);
        log(bus.getPlateNumber(), "Checked in (" + how.toLowerCase() + "): " + bk.getBookingId());
    }

    /** "Getting off at X?": an unconfirmed rider confirms they are on the bus. */
    public synchronized Booking confirmDropoff(String passengerId) throws InvalidInputException {
        Booking bk = getActiveBooking(passengerId);
        if (bk == null || !bk.isUnconfirmed())
            throw new InvalidInputException("There is nothing to confirm.");
        bk.setUnconfirmed(false);
        bk.setCheckIn("CONFIRMED");
        bk.clearAsk();
        log(bk.getBusPlate(), "Confirmed on board: " + bk.getBookingId() + " gets off at " + stopName(bk.getDropoffStopId()));
        return bk;
    }

    /** Riders who boarded here but have not checked in (the ones in doubt). */
    public synchronized Booking[] boardingSuspects(LoopBus b) {
        Booking[] here = boardedHere(b);
        Booking[] temp = new Booking[here.length];
        int n = 0;
        for (int i = 0; i < here.length; i++) if (!here[i].isCheckedIn()) temp[n++] = here[i];
        Booking[] result = new Booking[n];
        for (int i = 0; i < n; i++) result[i] = temp[i];
        return result;
    }

    /**
     * A camera count arrived. If it is lower than the tally while riders boarded at this stop,
     * the riders who did not check in are asked "are you on the bus?" for ASK_MILLIS.
     * If the counts match, nothing needs to be done.
     */
    private void startBoardingCheck(LoopBus b, int missing) {
        if (boardedHere(b).length == 0) return;
        if (missing <= 0) { b.setCheck("MATCH", 0, 0, 0); return; }
        Booking[] suspects = boardingSuspects(b);
        if (suspects.length == 0) { b.setCheck("MATCH", missing, 0, 0); return; }   // everyone checked in: camera error
        long deadline = System.currentTimeMillis() + ASK_MILLIS;
        for (int i = 0; i < suspects.length; i++) suspects[i].ask("BOARD", deadline);
        b.setCheck("ASK", missing, deadline, suspects.length);
        log(b.getPlateNumber(), "Camera counted " + missing + " fewer than booked: asking " + suspects.length + " rider(s) to confirm");
    }

    /**
     * Runs on every update: ends the 30-second questions.
     * Boarding check: if the riders still in doubt are no more than the missing people, the driver can
     * mark them all as no-shows with one tap (READY); if there are more, nobody can tell who is missing,
     * so they become "unconfirmed". Drop-off check: an unconfirmed rider is asked "getting off at X?"
     * when X is the bus's next required stop; no answer = no-show, so the bus does not stop (or can
     * take a shortcut) for someone who is not there.
     */
    public synchronized void tickChecks() {
        long now = System.currentTimeMillis();
        checkEarlier(now);
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if ("ASK".equals(b.getCheckPhase()) && now >= b.getCheckDeadline()) {
                Booking[] left = boardingSuspects(b);
                for (int k = 0; k < left.length; k++) left[k].clearAsk();
                if (left.length == 0) b.setCheck("MATCH", b.getCheckMissing(), 0, 0);
                else if (left.length <= b.getCheckMissing()) b.setCheck("READY", b.getCheckMissing(), 0, left.length);
                else {
                    for (int k = 0; k < left.length; k++) left[k].setUnconfirmed(true);
                    b.setCheck("UNCONFIRMED", b.getCheckMissing(), 0, left.length);
                    log(b.getPlateNumber(), left.length + " rider(s) unconfirmed: their drop-offs will be checked");
                }
            }
        }
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!Booking.BOARDED.equals(bk.getStatus()) || !bk.isUnconfirmed()) continue;
            LoopBus bus = findBus(bk.getBusPlate());
            if (bus == null) continue;
            if ("DROP".equals(bk.getAskType())) {
                if (now >= bk.getAskDeadline()) {
                    bk.clearAsk();
                    bk.setUnconfirmed(false);
                    bk.setStatus(Booking.NO_SHOW);           // the camera count already left them out
                    bk.setNoShowAt(now);
                    log(bus.getPlateNumber(), "No-show (did not confirm on board): " + bk.getBookingId()
                            + ", no stop needed at " + stopName(bk.getDropoffStopId()));
                    save();
                }
            } else if (bk.getDropoffStopId().equals(nextRequiredStop(bus.getPlateNumber()))) {
                bk.ask("DROP", now + ASK_MILLIS);
                log(bus.getPlateNumber(), "Asking " + bk.getBookingId() + " to confirm the stop at " + stopName(bk.getDropoffStopId()));
            }
        }
    }

    /**
     * E1: the driver card's list of riders the camera check could not place. Unconfirmed riders still on
     * the bus (waiting for their stop, or being asked now), riders who answered "yes" (still on board), and
     * riders who did not answer, for 2 minutes after they became no-shows.
     */
    public synchronized Booking[] unconfirmedList(LoopBus b) {
        long now = System.currentTimeMillis();
        Booking[] temp = new Booking[bookingCount];
        int n = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!bk.getBusPlate().equalsIgnoreCase(b.getPlateNumber())) continue;
            boolean onBus = Booking.BOARDED.equals(bk.getStatus()) && (bk.isUnconfirmed() || "CONFIRMED".equals(bk.getCheckIn()));
            boolean justMissed = Booking.NO_SHOW.equals(bk.getStatus()) && bk.getNoShowAt() > 0 && now - bk.getNoShowAt() < 120000;
            if (onBus || justMissed) temp[n++] = bk;
        }
        Booking[] result = new Booking[n];
        for (int i = 0; i < n; i++) result[i] = temp[i];
        return result;
    }

    /** An unconfirmed rider being asked "getting off at stopId?" on this bus, or null. */
    public synchronized Booking checkingDropAt(LoopBus b, String stopId) {
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (Booking.BOARDED.equals(bk.getStatus()) && bk.isUnconfirmed() && bk.getBusPlate().equalsIgnoreCase(b.getPlateNumber())
                    && bk.getDropoffStopId().equals(stopId) && "DROP".equals(bk.getAskType())) return bk;
        }
        return null;
    }

    /** True if the passenger can check in now (on the bus at their pickup, or asked by the system). */
    public synchronized boolean checkInOpen(Booking bk) {
        return canCheckIn(bk, bk == null ? null : findBus(bk.getBusPlate())) && !bk.isCheckedIn();
    }

    /** One tap after a camera mismatch: the riders still in doubt at this stop become no-shows. */
    public synchronized int noShowSuspects(DriverUser driver) throws InvalidInputException {
        LoopBus b = findBus(driver.getBusPlate());
        if (b == null || !"READY".equals(b.getCheckPhase()))
            throw new InvalidInputException("No-show is only possible when the camera counted fewer people than booked.");
        Booking[] left = boardingSuspects(b);
        for (int i = 0; i < left.length; i++) {
            left[i].setStatus(Booking.NO_SHOW);               // the camera count already left them out
            Booking next = findBooking(left[i].getNextLeg());
            if (next != null && Booking.WAITING.equals(next.getStatus())) next.setStatus(Booking.CANCELLED);
            log(b.getPlateNumber(), "No-show: " + left[i].getBookingId() + " at " + stopName(left[i].getPickupStopId()));
        }
        b.setCheck("DONE", b.getCheckMissing(), 0, left.length);
        assignWaitingLegs();
        save();
        return left.length;
    }

    /** The bus leaves a stop: riders still in doubt after a mismatch become unconfirmed; new bus code. */
    private void leaveStopCheck(LoopBus b, String leftStop) {
        String phase = b.getCheckPhase();
        if (("ASK".equals(phase) || "READY".equals(phase)) && leftStop != null) {
            Booking[] here = bookingsAt(b.getPlateNumber(), Booking.BOARDED, leftStop, true);
            for (int i = 0; i < here.length; i++) {
                if (!here[i].isCheckedIn()) { here[i].clearAsk(); here[i].setUnconfirmed(true); }
            }
        }
        b.setCheck("", 0, 0, 0);
        b.setBusCode("");
        b.setBusCode(newBusCode());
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
    /** A passenger waits for a later bus only if it gets them there at least this many minutes sooner. */
    public static final int WAIT_SAVING_MIN = 10;

    /**
     * For every active bus that serves the trip: {wait, ride, arrival} minutes (arrival = wait + ride),
     * or null for a bus that cannot take the trip. Index = bus index.
     */
    private int[][] tripTimes(String pid, String did) {
        int[][] t = new int[busCount][];
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (!b.isActive()) continue;
            ShuttleRoute line = findShuttleRoute(b.getRouteCode());
            if (line == null || !line.servesTrip(pid, did)) continue;
            Route r = drivePath(b, pid);
            Route ride = loopPath(line, pid, did);
            if (r == null || ride == null) continue;
            int wait = etaMinutes(b, r), rideMin = etaMinutes(b, ride);
            t[i] = new int[] { wait, rideMin, wait + rideMin };
        }
        return t;
    }

    /**
     * The bus to take (index), or -1. Rule: the bus that arrives at the destination first, but a
     * passenger does not wait for it if a bus that comes sooner gets them there less than
     * WAIT_SAVING_MIN minutes later. With skipFull, full buses are left out.
     */
    private int pickBus(int[][] t, boolean skipFull) {
        int fastest = -1;
        for (int i = 0; i < busCount; i++) {
            if (t[i] == null || (skipFull && buses[i].isFull())) continue;
            if (fastest < 0 || t[i][2] < t[fastest][2]) fastest = i;
        }
        if (fastest < 0) return -1;
        int pick = fastest;
        for (int i = 0; i < busCount; i++) {
            if (t[i] == null || (skipFull && buses[i].isFull())) continue;
            if (t[i][2] - t[fastest][2] < WAIT_SAVING_MIN && t[i][0] < t[pick][0]) pick = i;   // comes sooner, nearly as fast
        }
        return pick;
    }

    private LoopBus[] chooseBus(String pid, String did, Route[] pathOut) throws BusFullException {
        int[][] t = tripTimes(pid, did);
        int any = pickBus(t, false);       // Reassignment rule: the best bus if seats did not matter
        int free = pickBus(t, true);
        if (any < 0)
            throw new BusFullException("No shuttle is running on the loop right now.");
        if (free < 0)
            throw new BusFullException("All active shuttles are at 100% capacity. Please try again in a few minutes.");
        pathOut[0] = drivePath(buses[free], pid);
        return new LoopBus[] { buses[free], buses[any] };
    }

    // =====================================================================
    // On-board registration (rode without booking)
    // =====================================================================

    /**
     * Stops a passenger already on a bus can choose to get off at: every stop of the bus's loop
     * in driving order from where the bus is now (the stop it is at is left out). Empty if the
     * bus is unknown or not in service.
     */
    public synchronized String[] dropoffChoices(String plate) {
        LoopBus bus = findBus(plate);
        if (bus == null || !bus.isActive()) return new String[0];
        ShuttleRoute line = findShuttleRoute(bus.getRouteCode());
        if (line == null) return new String[0];
        int len = line.getStopCount();
        int pos = line.indexOf(bus.getCurrentStopId());
        String[] out = new String[len];
        int n = 0;
        for (int step = 1; step <= len; step++) {
            String id = line.getStopId(((pos < 0 ? 0 : pos) + step) % len);
            if (!id.equals(bus.getCurrentStopId())) out[n++] = id;
        }
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = out[i];
        return result;
    }

    /**
     * A passenger who got on a bus without booking tells the system where they get off.
     * A booking is created straight away as BOARDED (pickup = where the bus is now), so the
     * drop-off becomes a STOP in the driver's queue and no skip or shortcut misses it.
     */
    public synchronized Booking registerOnBoard(String passengerId, String plate, String dropoffId)
            throws InvalidInputException, InvalidStopSelectionException, DuplicateBookingException {
        Booking existing = getActiveBooking(passengerId);
        if (existing != null)
            throw new DuplicateBookingException("You already have an active booking (" + existing.getBookingId() + ", "
                    + existing.getStatus() + ").");
        LoopBus bus = findBus(plate);
        if (bus == null || !bus.isActive())
            throw new InvalidInputException("Bus " + clean(plate) + " was not found or is not in service. Check the plate number on the bus.");
        int d = findStopIndex(dropoffId);
        if (d < 0) throw new InvalidStopSelectionException("Please choose where you are getting off.");
        String did = stops[d].getStopId();
        if (did.equals(bus.getCurrentStopId()))
            throw new InvalidStopSelectionException("The bus is at " + stops[d].getName() + " now. Choose a stop further on.");
        ShuttleRoute line = findShuttleRoute(bus.getRouteCode());
        if (line == null || !line.serves(did))
            throw new InvalidStopSelectionException("Bus " + bus.getPlateNumber() + " does not go to " + stops[d].getName() + ".");
        // no "bus full" check: the passenger is already on this bus, so there is nothing to refuse
        Booking bk = new Booking("BK" + nextBookingNo, passengerId, bus.getCurrentStopId(), did, bus.getPlateNumber(),
                Booking.BOARDED, etaMinutes(bus, busPath(bus, did)), now(), "Registered on board (got on without booking)");
        nextBookingNo++;
        try {
            addBooking(bk);
        } catch (InvalidInputException e) {
            throw new InvalidStopSelectionException(e.getMessage()); // cannot normally happen
        }
        // one more person on board; never above capacity, because the camera may already have counted them
        bus.setOnboard(Math.min(bus.getOnboard() + 1, bus.getCapacity()));
        bk.setBoardedClock(bus.getDriveMinutes());
        log(bus.getPlateNumber(), "On board without booking: " + bk.getBookingId() + " gets off at " + stops[d].getName());
        save();
        return bk;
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
        promise(bk);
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
                promise(bk);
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
    // Punctuality with shortcuts (business rules 28-29)
    // =====================================================================

    /**
     * Rule 28: the earliest minutes this bus can reach a stop. It visits the stops it must serve first in
     * order (like the driver queue) and on each part takes the shortcut whenever the driver would be offered
     * one (the same test as shortcutOffer). Taking a shortcut can therefore never make the bus earlier than this.
     */
    public synchronized int fastestEtaMinutes(LoopBus b, String targetId) {
        if (b == null) return -1;
        if (targetId.equals(b.getCurrentStopId())) return 0;
        ShuttleRoute line = findShuttleRoute(b.getRouteCode());
        String[][] q = getDriverQueue(b.getPlateNumber());
        String at = b.getCurrentStopId();
        double km = 0;
        int stopsMade = 0;
        boolean first = true;
        for (int i = 0; i < q.length; i++) {
            if (!q[i][2].equals("STOP") || q[i][0].equals(at)) continue;
            String next = q[i][0];
            Route along = line == null ? null : loopPath(line, at, next);
            Route shortWay = shortestPath(at, next);
            if (along == null && shortWay == null) return etaMinutes(b, busPath(b, targetId));
            Route use = along == null ? shortWay : along;
            boolean offered = shortcutMode && shortWay != null && along != null
                    && along.getTotalKm() - shortWay.getTotalKm() >= b.getMinShortcutKm()
                    && !(first && next.equals(b.getDeclinedTo()));
            if (offered || (first && shortcutMode && next.equals(b.getShortcutTo()))) use = shortWay;
            km += use.getTotalKm();
            first = false;
            at = next;
            if (next.equals(targetId))
                return (int) Math.ceil(km / b.getSpeedKmh() * 60.0 + stopsMade * b.getMinutesPerStop());
            stopsMade++;
        }
        return etaMinutes(b, busPath(b, targetId));      // not a required stop (e.g. the bus is full): no shortcut
    }

    /** Rule 28: at booking the passenger is told to be at the stop by the earliest time the bus can come. */
    private void promise(Booking bk) {
        LoopBus b = findBus(bk.getBusPlate());
        int min = fastestEtaMinutes(b, bk.getPickupStopId());
        if (min >= 0) bk.setBeBy(System.currentTimeMillis() + min * 60000L);
    }

    /** "Be at the stop by" as HH:mm, or "" when there is no promise. */
    public static String clockText(long millis) {
        if (millis <= 0) return "";
        return new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date(millis));
    }

    /** {earliest, latest} minutes until the bus reaches the pickup: with every shortcut, and along the loop. */
    public synchronized int[] arrivalRange(Booking bk) {
        if (bk == null || !Booking.CONFIRMED.equals(bk.getStatus())) return null;
        LoopBus b = findBus(bk.getBusPlate());
        if (b == null) return null;
        int early = fastestEtaMinutes(b, bk.getPickupStopId());
        int late = Math.max(early, liveEtaMinutes(bk));
        return new int[] { early, late };
    }

    /**
     * Rule 29: on every update, if a waiting passenger's bus can now arrive at least a minute before the
     * promised time (a stop ahead was cancelled, the bus drove faster than expected, ...), the promise moves
     * earlier and the website tells the passenger "your bus is coming early".
     */
    private void checkEarlier(long now) {
        for (int i = 0; i < bookingCount; i++) {
            Booking bk = bookings[i];
            if (!Booking.CONFIRMED.equals(bk.getStatus()) || bk.getBeBy() <= 0) continue;
            LoopBus b = findBus(bk.getBusPlate());
            if (b == null || b.getCurrentStopId().equals(bk.getPickupStopId())) continue;
            int min = fastestEtaMinutes(b, bk.getPickupStopId());
            if (min < 0) continue;
            long can = now + min * 60000L;
            if (can <= bk.getBeBy() - 60000L) {
                bk.setBeBy(can);
                bk.movedEarlier();
                log(b.getPlateNumber(), "Coming early: " + bk.getBookingId() + " now be at "
                        + stopName(bk.getPickupStopId()) + " by " + clockText(can));
                save();
            }
        }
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
        String leftStopId = bus.getCurrentStopId();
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
        // the road just driven, stop by stop, so the map moves the bus along the streets (a shortcut too)
        Route driven = tookShortcut ? shortestPath(leftStopId, targetId)
                : (line == null ? shortestPath(leftStopId, targetId) : loopPath(line, leftStopId, targetId));
        bus.setLastLeg(stopIds(driven));
        bus.setCurrentStopId(targetId);
        bus.setSegmentFrom(targetId);           // the next part of the drive starts here
        bus.setShortcutTo(null);                // an advisory is only for one stretch
        leaveStopCheck(bus, leftStopId);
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
                CampusUser rider = findUser(bk.getPassengerId());
                if (rider instanceof StudentUser && ((StudentUser) rider).getMatricNo().equals("SIMULATED")) bk.setCheckIn("SIM");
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
            BusStop s = findStop(queue[i][0]);
            boolean near = s != null && metresBetween(lat, lon, s.getLatitude(), s.getLongitude()) <= GPS_ARRIVE_METRES;
            if (queue[i][2].equals("STOP")) {
                if (near) return "[GPS] " + driveToNextStop(plate);
                return null;
            }
            if (near) {
                // driving past a stop with nobody to pick up or drop off: the bus is now there, like in the
                // simulation, so the passengers' tickets, "stops away" and the ETA move on with it
                if (bus.getSegmentFrom() == null) bus.setSegmentFrom(bus.getCurrentStopId());
                bus.setCurrentStopId(queue[i][0]);
                save();
                return null;
            }
        }
        return null;
    }

    /** The stop IDs of a path, in order (empty for no path). */
    /**
     * Simulation: how long the bus needs for the leg it just drove, at the same steady pace the map draws it
     * (8 seconds per km). A normal one-stop hop fits in one 15-second step; a 5 km shortcut takes about 40 seconds,
     * so the bus does not race across campus to keep up with the next step.
     */
    private long legMillis(String[] leg) {
        double km = 0;
        for (int i = 0; i + 1 < leg.length; i++) {
            Route r = shortestPath(leg[i], leg[i + 1]);
            if (r != null) km += r.getTotalKm();
        }
        return (long) (km * 8000 * 1.1) + 2000;   // a little extra: road shapes are a bit longer, and the map polls every 2 s
    }

    private String[] stopIds(Route r) {
        if (r == null) return new String[0];
        String[] ids = new String[r.getLength()];
        for (int i = 0; i < ids.length; i++) ids[i] = stops[r.getStopIndex(i)].getStopId();
        return ids;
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
        tickChecks();
        if (!simulationMode) return;
        // the checks above run on every 5-second tick; buses (and new simulated bookings) only every SIM_STEP_MILLIS
        long now = System.currentTimeMillis();
        if (now - lastSimMove < SIM_STEP_MILLIS) return;
        lastSimMove = now;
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
            if (now < bus.getBusyUntil()) continue;          // still driving a long shortcut (see legMillis)
            String[][] queue = getDriverQueue(bus.getPlateNumber());
            if (queue.length == 0) continue;                 // no demand: the bus waits
            try {
                if (shortcutOffer(bus) != null) {
                    bus.setShortcutTo(nextRequiredStop(bus.getPlateNumber()));   // simulated drivers take every shortcut
                    driveToNextStop(bus.getPlateNumber());
                    simulateCctv(bus);
                } else if (queue[0][2].equals("STOP") || bus.getShortcutTo() != null) {
                    driveToNextStop(bus.getPlateNumber());
                    simulateCctv(bus);
                } else {
                    if (bus.getSegmentFrom() == null) bus.setSegmentFrom(bus.getCurrentStopId());
                    bus.setLastLeg(new String[] { bus.getCurrentStopId(), queue[0][0] });
                    bus.setCurrentStopId(queue[0][0]);        // pass a route stop with no demand
                }
                bus.setBusyUntil(now + legMillis(bus.getLastLeg()));
            } catch (InvalidInputException e) {
                // bus went out of service meanwhile
            }
        }
        assignWaitingLegs();
        save();
    }

    /** Simulation mode: a bus moves one stop every 15 seconds, so a demo can show check-in and the camera check. */
    public static final long SIM_STEP_MILLIS = 15000;
    private long lastSimMove = 0;

    /** Member 3's simulated CCTV sensors (simulation mode only). */
    private OccupancySensorSimulator sensors = new OccupancySensorSimulator();

    /**
     * Simulated CCTV after a bus serves a stop: the sensor simulator adds random walk-on riders and
     * people getting off, the way a real camera would see them. The reading then goes through the
     * same cross-check as the phone camera.
     */
    private void simulateCctv(LoopBus bus) {
        if (Math.random() > 0.35) return;              // cameras report every few stops
        String[] names = { stopName(bus.getCurrentStopId()) };
        int[] walkOns = { (int) (Math.random() * 6) }; // unbooked riders at this stop (0-5)
        sensors.updateOccupancy(bus.getPlateNumber(), bus.getOnboard(), bus.getCapacity(), 0, names, walkOns);
        int seen = sensors.getCurrentSeatsUsed(bus.getPlateNumber());
        if (seen < 0 || seen > bus.getCapacity()) return;
        try {
            updateOccupancy(bus.getPlateNumber(), seen, 0);
        } catch (InvalidInputException e) {
            // reading out of range: ignore it, like a dropped camera frame
        }
    }

    // =====================================================================
    // Demand forecast (predictive operations)
    // =====================================================================

    /** A stop with at least this many people waiting right now is flagged as crowded. */
    public static final int CROWDED_STOP = 5;

    /** Bookings per hour of the day (index 0-23), from all bookings so far (the demand history). */
    public synchronized int[] bookingsByHour() {
        int[] hours = new int[24];
        for (int i = 0; i < bookingCount; i++) {
            int h = hourOf(bookings[i].getCreatedAt());
            if (h >= 0) hours[h]++;
        }
        return hours;
    }

    private static int hourOf(String createdAt) {
        try {
            return Integer.parseInt(createdAt.substring(11, 13));
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Peak hours: hours with at least 1.5 times the average bookings of the hours that have any
     * bookings (and at least 3 bookings). Returned busiest first.
     */
    public synchronized int[] peakHours() {
        int[] hours = bookingsByHour();
        int used = 0, total = 0;
        for (int h = 0; h < 24; h++) if (hours[h] > 0) { used++; total += hours[h]; }
        int[] peaks = new int[24];
        int n = 0;
        if (used == 0) return new int[0];
        double average = (double) total / used;
        for (int h = 0; h < 24; h++) if (hours[h] >= 3 && hours[h] >= average * 1.5) peaks[n++] = h;
        // busiest first (insertion sort on plain arrays)
        for (int i = 1; i < n; i++) {
            int h = peaks[i], j = i - 1;
            while (j >= 0 && hours[peaks[j]] < hours[h]) { peaks[j + 1] = peaks[j]; j--; }
            peaks[j + 1] = h;
        }
        int[] result = new int[n];
        for (int i = 0; i < n; i++) result[i] = peaks[i];
        return result;
    }

    /** The pickup stop with most bookings in a given hour, or null. */
    public synchronized String busiestStopInHour(int hour) {
        int[] counts = new int[stopCount];
        for (int i = 0; i < bookingCount; i++) {
            if (hourOf(bookings[i].getCreatedAt()) != hour) continue;
            int s = findStopIndex(bookings[i].getPickupStopId());
            if (s >= 0) counts[s]++;
        }
        int best = -1;
        for (int i = 0; i < stopCount; i++) if (counts[i] > 0 && (best < 0 || counts[i] > counts[best])) best = i;
        return best < 0 ? null : stops[best].getStopId();
    }

    /** "8 AM" style label for an hour. */
    public static String hourLabel(int h) {
        return (h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " AM" : " PM");
    }

    /**
     * Forecast lines for Dispatch, the report and the AI advisor: each peak hour with its busiest
     * stop and a recommendation, a warning when a peak starts within the next hour, and stops that
     * are crowded right now.
     */
    public synchronized String[] demandForecast() {
        int[] hours = bookingsByHour();
        int[] peaks = peakHours();
        String[] lines = new String[peaks.length + stopCount + 2];
        int n = 0;
        int now = clock().getHour();
        for (int i = 0; i < peaks.length; i++) {
            int h = peaks[i];
            if (h == now || h == (now + 1) % 24) {
                String stop = busiestStopInHour(h);
                lines[n++] = "PEAK SOON: " + hourLabel(h) + " - " + hourLabel((h + 1) % 24) + " is a peak hour ("
                        + hours[h] + " bookings so far)" + (stop == null ? "" : ", busiest at " + stopName(stop))
                        + ". Have every bus in service" + (stop == null ? "." : " and send an express bus towards " + stopName(stop) + " before it starts.");
            }
        }
        for (int i = 0; i < peaks.length && i < 3; i++) {
            int h = peaks[i];
            String stop = busiestStopInHour(h);
            lines[n++] = "Peak " + hourLabel(h) + " - " + hourLabel((h + 1) % 24) + ": " + hours[h] + " bookings"
                    + (stop == null ? "" : ", busiest pickup " + stopName(stop))
                    + ". Recommendation: start an extra bus " + (stop == null ? "" : "towards " + stopName(stop) + " ")
                    + "15 minutes before " + hourLabel(h) + ".";
        }
        for (int i = 0; i < stopCount; i++) {
            int w = waitingAt(stops[i].getStopId());
            if (w >= CROWDED_STOP) lines[n++] = "CROWDED NOW: " + w + " people waiting at " + stops[i].getName() + ".";
        }
        if (n == 0) lines[n++] = "No peak hours found yet: more bookings are needed to see a pattern.";
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = lines[i];
        return result;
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
        sb.append("DEMAND FORECAST (from the booking history)\n");
        String[] forecast = demandForecast();
        for (int i = 0; i < forecast.length; i++) sb.append("  ").append(forecast[i]).append("\n");
        sb.append("\nCCTV CHECKS (camera count vs boarding tally, flagged when they differ by ").append(CCTV_TOLERANCE).append(" or more)\n");
        int checked = 0;
        for (int i = 0; i < busCount; i++) {
            LoopBus b = buses[i];
            if (b.getCctvCount() < 0) continue;
            checked++;
            sb.append(String.format("  %-10s %s camera %d, tally %d%s%n", b.getPlateNumber(), b.getCctvTime(), b.getCctvCount(),
                    b.getTallyCount(), cctvMismatch(b) ? "  <== MISMATCH" : "  ok"));
        }
        if (checked == 0) sb.append("  No camera readings yet.\n");
        sb.append("\n");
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
