package smarttransit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Enumeration;
import java.util.concurrent.Executors;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Web frontend for NextStop, built only with the JDK's own HTTP server
 * (com.sun.net.httpserver), so no external libraries are needed.
 *
 *  - Serves the NextStop website (web/index.html): one website for
 *    passengers, drivers and admins that works on phones and laptops.
 *  - Serves a small JSON API under /api/ that calls the same TransitSystem
 *    methods (all processing is in Java; the browser only displays the replies).
 *  - Runs HTTPS on port 8443 with a locally generated certificate (phones only
 *    allow GPS on HTTPS) and plain HTTP on port 8080 for this laptop.
 *
 * Requests use form encoding (a=1&b=2) and replies are JSON built by hand.
 * The only Map-like object used is the JDK server's own header object, through
 * its get/set methods; all NextStop data stays in plain arrays.
 */
public class WebServer {
    private TransitSystem system;
    private AIFeatures ai;
    private FileManager fileManager;

    // login sessions in plain arrays
    // login sessions in plain arrays; only a SHA-256 hash of each token is kept,
    // and they are saved to data/sessions.txt so a server restart does not log everyone out
    private static final long SESSION_DAYS = 7;
    private String[] tokens = new String[500];      // SHA-256 of the token
    private String[] tokenUsers = new String[500];
    private long[] tokenTimes = new long[500];
    private int tokenCount = 0;
    private SecureRandom random = new SecureRandom();

    private int httpsPort;
    private int httpPort;
    private boolean httpsOn = false;
    private File webRoot = new File("web");
    private File certDir = new File("cert");

    public WebServer(TransitSystem system, AIFeatures ai, FileManager fileManager) {
        this.system = system;
        this.ai = ai;
        this.fileManager = fileManager;
        loadSessions();
    }

    // =====================================================================
    // Start-up
    // =====================================================================

    public void start() throws IOException {
        // Cloud hosting gives the port in the PORT environment variable and provides
        // HTTPS itself, so then we open just that one plain HTTP port and skip our own certificate.
        String cloudPort = System.getenv("PORT");
        if (cloudPort != null && !cloudPort.trim().isEmpty()) {
            startCloud(parsePort(cloudPort.trim(), 10000));
            return;
        }
        httpsPort = parsePort(FileManager.readConfig("HTTPS_PORT", "8443"), 8443);
        httpPort = parsePort(FileManager.readConfig("HTTP_PORT", "8080"), 8080);
        String[] ips = lanAddresses();

        SSLContext ssl = null;
        try {
            ssl = createSslContext(ips);
        } catch (Exception e) {
            System.out.println("Warning: HTTPS is off (" + e.getMessage() + "). Phones will not get GPS.");
        }
        // open both ports first, so nothing starts if one of them is busy
        HttpsServer https = null;
        if (ssl != null) {
            https = (HttpsServer) openPort(httpsPort, ssl, null);
        }
        HttpServer http;
        try {
            http = openPort(httpPort, null, "HTTP_PORT");
        } catch (IOException e) {
            if (https != null) https.stop(0);
            throw e;
        }
        if (https != null) {
            https.setHttpsConfigurator(new HttpsConfigurator(ssl));
            https.createContext("/", this::handle);
            https.setExecutor(Executors.newFixedThreadPool(16));
            https.start();
            httpsOn = true;
        }
        http.createContext("/", this::handleHttp);
        http.setExecutor(Executors.newFixedThreadPool(8));
        http.start();
        startSimulationTicker();

        System.out.println();
        System.out.println("NextStop web server is running.");
        System.out.println("  Website (this laptop):       http://localhost:" + httpPort + "/");
        for (int i = 0; i < ips.length; i++) {
            if (httpsOn) {
                System.out.println("  Website (phones, same Wi-Fi): https://" + ips[i] + ":" + httpsPort + "/");
                System.out.println("  Certificate for phones:      http://" + ips[i] + ":" + httpPort + "/cert");
            } else {
                System.out.println("  Website (phones, no GPS):    http://" + ips[i] + ":" + httpPort + "/");
            }
        }
        if (ips.length == 0) System.out.println("  (No Wi-Fi address found. Connect the laptop to Wi-Fi for phones.)");
    }

    /** Cloud mode: one plain HTTP port; the hosting service adds HTTPS in front of it. */
    private void startCloud(int port) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/", this::handle);        // no redirect: every visitor gets the website directly
        http.setExecutor(Executors.newFixedThreadPool(16));
        http.start();
        startSimulationTicker();
        System.out.println();
        System.out.println("NextStop web server is running in cloud mode on port " + port
                + " (HTTPS is provided by the hosting service).");
    }

    /**
     * Every 5 seconds: the 30-second check-in questions and the "bus coming early" check; in simulation mode
     * the buses also move one stop every 15 seconds (TransitSystem.SIM_STEP_MILLIS).
     */
    private void startSimulationTicker() {
        java.util.concurrent.ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "simulation");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(() -> {
            try {
                system.simulateStep();
            } catch (Exception e) {
                System.out.println("Simulation error: " + e);
            }
        }, 5, 5, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Binds one port and explains clearly what to do when it is already taken. */
    private static HttpServer openPort(int port, SSLContext ssl, String key) throws IOException {
        try {
            if (ssl != null) return HttpsServer.create(new InetSocketAddress(port), 0);
            return HttpServer.create(new InetSocketAddress(port), 0);
        } catch (java.net.BindException e) {
            String name = ssl != null ? "HTTPS_PORT" : key;
            throw new IOException("port " + port + " is already in use.\n"
                    + "  - Is NextStop already running? Stop the other run (red stop button in NetBeans,\n"
                    + "    or end the Java task in Task Manager), then try again.\n"
                    + "  - Or another program (XAMPP, Tomcat, GlassFish...) uses it: add a line such as\n"
                    + "    " + name + "=" + (port + 1000) + " to config.txt and run again.");
        }
    }

    private static int parsePort(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** IPv4 addresses of this computer on its networks (Wi-Fi, Ethernet, hotspot). */
    private static String[] lanAddresses() {
        String[] temp = new String[20];
        int n = 0;
        try {
            Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
            while (nets != null && nets.hasMoreElements() && n < temp.length) {
                NetworkInterface ni = nets.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements() && n < temp.length) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                        temp[n] = a.getHostAddress();
                        n++;
                    }
                }
            }
        } catch (IOException e) {
            // no network
        }
        String[] result = new String[n];
        for (int i = 0; i < n; i++) result[i] = temp[i];
        return result;
    }

    // =====================================================================
    // Local certificate authority (created once with the JDK's keytool)
    // =====================================================================

    /**
     * Creates cert/ca.p12 (a local certificate authority, made once) and
     * cert/server.p12 (the server certificate, remade when the Wi-Fi address
     * changes). Phones can install cert/smarttransit-ca.crt once to remove the
     * browser warning; without it they tap "Advanced > Proceed".
     */
    private SSLContext createSslContext(String[] ips) throws Exception {
        certDir.mkdirs();
        String pw = FileManager.readConfig("KEYSTORE_PASSWORD", "smarttransit");
        File ca = new File(certDir, "ca.p12");
        File caCrt = new File(certDir, "smarttransit-ca.crt");
        File server = new File(certDir, "server.p12");
        File ipsFile = new File(certDir, "ips.txt");

        String san = "dns:localhost,ip:127.0.0.1";
        String extraHost = FileManager.readConfig("PUBLIC_HOST", "");
        if (!extraHost.isEmpty()) san += (extraHost.matches("[0-9.]+") ? ",ip:" : ",dns:") + extraHost;
        for (int i = 0; i < ips.length; i++) san += ",ip:" + ips[i];

        if (!ca.exists() || !caCrt.exists()) {
            System.out.println("Creating local certificate authority (one time)...");
            ca.delete();
            server.delete();
            keytool("-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650",
                    "-storetype", "PKCS12", "-keystore", ca.getPath(), "-storepass", pw,
                    "-dname", "CN=NextStop Local CA, O=NextStop",
                    "-ext", "BC:c=ca:true", "-ext", "KU:c=keyCertSign,cRLSign");
            keytool("-exportcert", "-rfc", "-alias", "ca", "-keystore", ca.getPath(), "-storepass", pw,
                    "-file", caCrt.getPath());
        }

        String oldSan = ipsFile.exists() ? new String(Files.readAllBytes(ipsFile.toPath()), StandardCharsets.UTF_8).trim() : "";
        if (!server.exists() || !oldSan.equals(san)) {
            System.out.println("Creating server certificate for " + san + " ...");
            server.delete();
            File csr = new File(certDir, "server.csr");
            File crt = new File(certDir, "server.crt");
            keytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048", "-validity", "397",
                    "-storetype", "PKCS12", "-keystore", server.getPath(), "-storepass", pw,
                    "-dname", "CN=NextStop Server, O=NextStop");
            keytool("-certreq", "-alias", "server", "-keystore", server.getPath(), "-storepass", pw,
                    "-file", csr.getPath());
            keytool("-gencert", "-alias", "ca", "-keystore", ca.getPath(), "-storepass", pw, "-rfc",
                    "-infile", csr.getPath(), "-outfile", crt.getPath(), "-validity", "397",
                    "-ext", "SAN=" + san, "-ext", "KU:c=digitalSignature,keyEncipherment", "-ext", "EKU=serverAuth");
            keytool("-importcert", "-noprompt", "-alias", "ca", "-keystore", server.getPath(), "-storepass", pw,
                    "-file", caCrt.getPath());
            keytool("-importcert", "-noprompt", "-alias", "server", "-keystore", server.getPath(), "-storepass", pw,
                    "-file", crt.getPath());
            csr.delete();
            Files.write(ipsFile.toPath(), san.getBytes(StandardCharsets.UTF_8));
        }

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(server)) {
            ks.load(in, pw.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pw.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    /** Runs the JDK's keytool program with the given arguments. */
    private static void keytool(String... args) throws Exception {
        String exe = System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool";
        File tool = new File(System.getProperty("java.home"), "bin" + File.separator + exe);
        String[] cmd = new String[args.length + 1];
        cmd[0] = tool.exists() ? tool.getPath() : "keytool";
        for (int i = 0; i < args.length; i++) cmd[i + 1] = args[i];
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IOException("keytool " + args[0] + " failed: " + output.trim());
    }

    // =====================================================================
    // Request handling
    // =====================================================================

    /** Plain HTTP: this laptop and the certificate download are served; phones are sent to HTTPS. */
    private void handleHttp(HttpExchange ex) throws IOException {
        String host = ex.getRequestHeaders().getFirst("Host");
        if (host == null) host = "localhost";
        String hostOnly = host.startsWith("[") ? host : host.replaceAll(":\\d+$", "");
        boolean local = hostOnly.equals("localhost") || hostOnly.equals("127.0.0.1");
        String path = ex.getRequestURI().getPath();
        if (httpsOn && !local && !path.startsWith("/cert")) {
            ex.getResponseHeaders().set("Location", "https://" + hostOnly + ":" + httpsPort + ex.getRequestURI());
            ex.sendResponseHeaders(302, -1);
            ex.close();
            return;
        }
        handle(ex);
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.startsWith("/api/")) handleApi(ex, path);
            else serveStatic(ex, path);
        } catch (Exception e) {
            System.out.println("Web error: " + e);
            try {
                sendError(ex, 500, "Server error: " + e.getMessage(), "ServerError");
            } catch (IOException ignored) {
                // response already started
            }
        } finally {
            ex.close();
        }
    }

    private void serveStatic(HttpExchange ex, String path) throws IOException {
        File f;
        String type = null;
        if (path.equals("/") || path.equals("/index.html")) f = new File(webRoot, "index.html");
        else if (path.startsWith("/cert")) {
            f = new File(certDir, "smarttransit-ca.crt");
            type = "application/x-x509-ca-cert";
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"smarttransit-ca.crt\"");
        } else {
            if (path.contains("..")) {
                sendText(ex, 400, "Bad path");
                return;
            }
            f = new File(webRoot, path.substring(1));
        }
        if (!f.isFile()) {
            sendText(ex, 404, "Not found");
            return;
        }
        if (type == null) type = contentType(f.getName());
        byte[] bytes = Files.readAllBytes(f.toPath());
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String contentType(String name) {
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".webmanifest") || name.endsWith(".json")) return "application/manifest+json";
        if (name.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    // =====================================================================
    // JSON API
    // =====================================================================

    private void handleApi(HttpExchange ex, String path) throws Exception {
        String method = ex.getRequestMethod();
        String data = "";
        if (method.equals("POST")) {
            try (InputStream in = ex.getRequestBody()) {
                data = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        String query = ex.getRequestURI().getRawQuery();
        if (query != null) data = data + "&" + query;

        try {
            // ---------- public ----------
            if (path.equals("/api/state")) {
                sendJson(ex, 200, stateJson());
                return;
            }
            if (path.equals("/api/login") && method.equals("POST")) {
                CampusUser u = system.login(param(data, "id"), param(data, "password"));
                String role = param(data, "role");          // PASSENGER or DRIVER, chosen on the login page
                if (!role.isEmpty() && !role.equalsIgnoreCase(u.getRole()))
                    throw new AuthenticationException("This is a " + u.getRole().toLowerCase() + " account. Choose \""
                            + (u instanceof DriverUser ? "Driver" : "Passenger") + "\" at the top of the login page.");
                sendJson(ex, 200, loginJson(u));
                return;
            }
            if (path.equals("/api/signup") && method.equals("POST")) {
                StudentUser u = system.signUp(param(data, "id"), param(data, "name"), param(data, "password"), param(data, "matric"));
                String code = system.createRecoveryCode(u);
                String json = loginJson(u);
                sendJson(ex, 200, json.substring(0, json.length() - 1) + ",\"recoveryCode\":" + str(code) + "}");
                return;
            }
            if (path.equals("/api/reset-password") && method.equals("POST")) {
                String code = system.resetPassword(param(data, "id"), param(data, "code"), param(data, "password"));
                sendJson(ex, 200, "{\"recoveryCode\":" + str(code) + "}");
                return;
            }

            // ---------- logged in ----------
            CampusUser user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Please log in again.", "AuthenticationException");
                return;
            }
            if (path.equals("/api/logout")) {
                removeToken(ex.getRequestHeaders().getFirst("X-Token"));
                sendJson(ex, 200, "{\"ok\":true}");
                return;
            }
            if (path.equals("/api/me")) {
                sendJson(ex, 200, "{\"user\":" + userJson(user) + "}");
                return;
            }

            if (path.startsWith("/api/passenger/") || path.equals("/api/ai/commuter")) {
                if (!(user instanceof StudentUser)) {
                    sendError(ex, 403, "Only passengers can do this.", "AuthenticationException");
                    return;
                }
                passengerApi(ex, path, data, user);
                return;
            }
            if (path.startsWith("/api/driver/")) {
                if (!(user instanceof DriverUser)) {
                    sendError(ex, 403, "Only drivers can do this.", "AuthenticationException");
                    return;
                }
                driverApi(ex, path, data, (DriverUser) user);
                return;
            }
            if (path.startsWith("/api/fleet/") || path.equals("/api/ai/dispatch")) {
                if (!(user instanceof DriverUser)) {
                    sendError(ex, 403, "Only drivers can do this.", "AuthenticationException");
                    return;
                }
                fleetApi(ex, path, data, (DriverUser) user);
                return;
            }
            sendError(ex, 404, "Unknown API " + path, "NotFound");
        } catch (AuthenticationException e) {
            sendError(ex, 401, e.getMessage(), e);
        } catch (BusFullException | DuplicateBookingException | ServiceUnavailableException e) {
            sendError(ex, 409, e.getMessage(), e);
        } catch (InvalidStopSelectionException | InvalidInputException e) {
            sendError(ex, 400, e.getMessage(), e);
        }
    }

    private void passengerApi(HttpExchange ex, String path, String data, CampusUser user) throws Exception {
        String id = user.getUserId();
        if (path.equals("/api/passenger/booking")) {
            system.tickChecks();
            Booking active = system.getActiveBooking(id);
            Booking latest = system.getLatestBooking(id);
            StringBuilder history = new StringBuilder("[");
            int n = 0;
            for (int i = system.getBookingCount() - 1; i >= 0 && n < 10; i--) {
                Booking bk = system.getBooking(i);
                if (bk.getPassengerId().equalsIgnoreCase(id)) {
                    if (n > 0) history.append(',');
                    history.append(bookingJson(bk));
                    n++;
                }
            }
            history.append(']');
            sendJson(ex, 200, "{\"active\":" + (active == null ? "null" : bookingJson(active))
                    + ",\"latest\":" + (latest == null ? "null" : bookingJson(latest))
                    + ",\"history\":" + history + "}");
        } else if (path.equals("/api/passenger/book")) {
            Booking bk = system.bookRide(id, param(data, "pickup"), param(data, "dropoff"));
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/passenger/walk")) {
            // walking route from the phone's location to the pickup of a CONFIRMED booking (worked out in Java)
            Booking bk = system.getActiveBooking(id);
            if (bk == null || !Booking.CONFIRMED.equals(bk.getStatus())) {
                sendJson(ex, 200, "{\"walk\":null}");
                return;
            }
            double lat, lon;
            try {
                lat = Double.parseDouble(param(data, "lat"));
                lon = Double.parseDouble(param(data, "lon"));
            } catch (NumberFormatException e) {
                throw new InvalidInputException("Invalid location.");
            }
            BusStop stop = system.findStop(bk.getPickupStopId());
            double straight = TransitSystem.metresBetween(lat, lon, stop.getLatitude(), stop.getLongitude());
            if (straight <= 40) {                         // already at the stop
                sendJson(ex, 200, "{\"walk\":{\"atStop\":true,\"stop\":" + str(stop.getName()) + "}}");
                return;
            }
            WalkRouter w = WalkRouter.route(lat, lon, stop.getLatitude(), stop.getLongitude());
            StringBuilder pts = new StringBuilder("[");
            double[][] p = w.getPoints();
            for (int i = 0; i < p.length; i++) pts.append(i > 0 ? "," : "").append('[').append(p[i][0]).append(',').append(p[i][1]).append(']');
            pts.append(']');
            sendJson(ex, 200, "{\"walk\":{\"atStop\":false,\"stop\":" + str(stop.getName()) + ",\"metres\":"
                    + Math.round(w.getMetres()) + ",\"minutes\":" + w.getMinutes() + ",\"onRoads\":" + w.isOnRoads()
                    + ",\"points\":" + pts + "}}");
        } else if (path.equals("/api/passenger/presence")) {
            // the phone's location while the bus is at the pickup: within 50 m = checked in automatically
            double lat, lon;
            try {
                lat = Double.parseDouble(param(data, "lat"));
                lon = Double.parseDouble(param(data, "lon"));
            } catch (NumberFormatException e) {
                throw new InvalidInputException("Invalid location.");
            }
            Booking bk = system.reportPresence(id, lat, lon);
            sendJson(ex, 200, "{\"booking\":" + (bk == null ? "null" : bookingJson(bk)) + "}");
        } else if (path.equals("/api/passenger/checkin")) {
            // a code from another bus means the passenger got on the wrong bus: offer to switch
            Booking mine = system.getActiveBooking(id);
            LoopBus coded = system.findBusByCode(param(data, "code"));
            if (mine != null && coded != null && !coded.getPlateNumber().equalsIgnoreCase(mine.getBusPlate())) {
                sendJson(ex, 200, "{\"wrongBus\":{\"plate\":" + str(coded.getPlateNumber()) + ",\"line\":"
                        + str(coded.getRouteCode()) + "}}");
                return;
            }
            Booking bk = system.checkIn(id, param(data, "lat"), param(data, "lon"), param(data, "code"));
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/passenger/switch-bus")) {
            Booking bk = system.switchBus(id, param(data, "code"), param(data, "plate"));
            String[] adv = system.switchAdvice(bk);
            StringBuilder a = new StringBuilder("{\"stay\":").append(adv.length > 0 ? adv[0] : "-1");
            if (adv.length == 4) a.append(",\"stopId\":").append(str(adv[1])).append(",\"stop\":").append(str(system.stopName(adv[1])))
                    .append(",\"via\":").append(adv[2]).append(",\"line\":").append(str(adv[3]));
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + ",\"advice\":" + a.append('}') + "}");
        } else if (path.equals("/api/passenger/get-off")) {
            Booking bk = system.getOffAt(id, param(data, "stop"));
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/passenger/confirm-drop")) {
            Booking bk = system.confirmDropoff(id);
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/passenger/onboard-stops")) {
            // drop-off choices for a passenger already on a bus, in driving order (worked out in Java)
            String[] ids = system.dropoffChoices(param(data, "plate"));
            StringBuilder sb = new StringBuilder("{\"stops\":[");
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) sb.append(',');
                sb.append("{\"id\":").append(str(ids[i])).append(",\"name\":").append(str(system.stopName(ids[i]))).append('}');
            }
            sendJson(ex, 200, sb.append("]}").toString());
        } else if (path.equals("/api/passenger/onboard")) {
            Booking bk = system.registerOnBoard(id, param(data, "plate"), param(data, "dropoff"));
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/passenger/options")) {
            // A / B lines on the booking screen: worked out in Java, the website only shows them
            String p = param(data, "pickup"), d = param(data, "dropoff");
            String[][] rows = system.tripOptions(p, d);
            // why the first (recommended) loop is better than the other one, for the green line
            String advice = "null";
            if (rows.length > 1 && rows[0][7].equals("1") && Integer.parseInt(rows[1][2]) >= 0) {
                int w0 = Integer.parseInt(rows[0][2]), a0 = Integer.parseInt(rows[0][5]);
                int w1 = Integer.parseInt(rows[1][2]), a1 = Integer.parseInt(rows[1][5]);
                if (w0 > w1) advice = "{\"type\":\"wait\",\"w\":" + (w0 - w1) + ",\"s\":" + (a1 - a0) + "}";
                else if (a0 > a1) advice = "{\"type\":\"sooner\",\"w\":" + (w1 - w0) + ",\"s\":" + (a0 - a1) + "}";
                else advice = "{\"type\":\"both\"}";
            }
            StringBuilder sb = new StringBuilder("{\"advice\":" + advice + ",\"options\":[");
            for (int i = 0; i < rows.length; i++) {
                ShuttleRoute line = system.findShuttleRoute(rows[i][0]);
                Route ride = line == null ? null : system.loopPath(line, p, d);
                if (i > 0) sb.append(',');
                sb.append("{\"code\":").append(str(rows[i][0])).append(",\"hops\":").append(rows[i][1])
                  .append(",\"wait\":").append(rows[i][2]).append(",\"seats\":").append(rows[i][3])
                  .append(",\"ride\":").append(rows[i][4]).append(",\"arrive\":").append(rows[i][5])
                  .append(",\"plate\":").append(str(rows[i][6])).append(",\"best\":").append(rows[i][7].equals("1"))
                  .append(",\"path\":").append(ride == null ? "[]" : stopIdArray(ride)).append('}');
            }
            sendJson(ex, 200, sb.append("]}").toString());
        } else if (path.equals("/api/passenger/recovery-code")) {
            sendJson(ex, 200, "{\"recoveryCode\":" + str(system.createRecoveryCode((StudentUser) user)) + "}");
        } else if (path.equals("/api/passenger/cancel")) {
            Booking bk = system.cancelBooking(id);
            sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
        } else if (path.equals("/api/ai/commuter")) {
            String reply = ai.commuterAssistant(id, param(data, "question"));
            sendJson(ex, 200, "{\"reply\":" + str(reply) + ",\"offline\":" + reply.startsWith("[AI offline]") + "}");
        } else {
            sendError(ex, 404, "Unknown API " + path, "NotFound");
        }
    }

    private void driverApi(HttpExchange ex, String path, String data, DriverUser driver) throws Exception {
        String plate = driver.getBusPlate();
        if (path.equals("/api/driver/queue")) {
            system.tickChecks();
            LoopBus bus = system.findBus(plate);
            String[][] q = system.getDriverQueue(plate);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"bus\":").append(bus == null ? "null" : busJson(bus));
            sb.append(",\"plate\":").append(str(plate));
            sb.append(",\"queue\":[");
            for (int i = 0; i < q.length; i++) {
                BusStop s = system.findStop(q[i][0]);
                if (i > 0) sb.append(',');
                sb.append("{\"stopId\":").append(str(q[i][0])).append(",\"name\":").append(str(q[i][1]))
                  .append(",\"action\":").append(str(q[i][2])).append(",\"pickups\":").append(q[i][3])
                  .append(",\"dropoffs\":").append(q[i][4])
                  .append(",\"lat\":").append(s.getLatitude()).append(",\"lon\":").append(s.getLongitude()).append('}');
            }
            sb.append("],\"log\":").append(stringArray(system.getTripLog(plate, 15)));
            // the "Next stop" card: first STOP in the queue, distance, and who boards / gets off there
            String nextStop = null;
            for (int i = 0; i < q.length && nextStop == null; i++) if (q[i][2].equals("STOP")) nextStop = q[i][0];
            if (bus != null && nextStop != null) {
                Route r = system.drivePath(bus, nextStop);
                Route along = system.busPath(bus, nextStop);    // the official route, to show what a shortcut saves
                sb.append(",\"next\":{\"stopId\":").append(str(nextStop))
                  .append(",\"routeKm\":").append(along == null ? 0 : Math.round(along.getTotalKm() * 10) / 10.0)
                  .append(",\"shortcut\":").append(nextStop.equals(bus.getShortcutTo()))   // driver took a shortcut
                  .append(",\"via\":").append(r == null ? "[]" : viaJson(r))
                  .append(",\"offer\":").append(offerJson(bus, system.shortcutOffer(bus)))
                  .append(",\"name\":").append(str(system.stopName(nextStop)))
                  .append(",\"km\":").append(r == null ? 0 : Math.round(r.getTotalKm() * 10) / 10.0)
                  .append(",\"min\":").append(system.etaMinutes(bus, r))
                  .append(",\"boarding\":").append(riderList(system.bookingsAt(plate, Booking.CONFIRMED, nextStop, true)))
                  .append(",\"leaving\":").append(riderList(system.bookingsAt(plate, Booking.BOARDED, nextStop, false)))
                  .append(",\"checking\":").append(system.checkingDropAt(bus, nextStop) != null).append('}');
            } else {
                sb.append(",\"next\":null");
            }
            // passengers who boarded at the stop the bus is at now, with ✓ (checked in) or ⚠
            sb.append(",\"boardedHere\":").append(bus == null ? "[]" : riderList(system.boardedHere(bus)));
            // the bus code for passengers without location, and the camera check at this stop
            if (bus != null) {
                long left = Math.max(0, (bus.getCheckDeadline() - System.currentTimeMillis() + 999) / 1000);
                sb.append(",\"busCode\":").append(str(system.busCode(bus)))
                  .append(",\"check\":{\"phase\":").append(str(bus.getCheckPhase()))
                  .append(",\"missing\":").append(bus.getCheckMissing())
                  .append(",\"count\":").append(bus.getCheckCount())
                  .append(",\"secondsLeft\":").append(left).append('}');
                // E1: riders the camera check could not place, and what happened to them
                Booking[] unc = system.unconfirmedList(bus);
                long nowMs = System.currentTimeMillis();
                sb.append(",\"unconfirmed\":[");
                for (int i = 0; i < unc.length; i++) {
                    Booking u = unc[i];
                    CampusUser who = system.findUser(u.getPassengerId());
                    String st = Booking.NO_SHOW.equals(u.getStatus()) ? "NOSHOW" : !u.isUnconfirmed() ? "OK"
                            : "DROP".equals(u.getAskType()) ? "ASK" : "WAIT";
                    if (i > 0) sb.append(',');
                    sb.append("{\"id\":").append(str(u.getBookingId()))
                      .append(",\"name\":").append(str(who == null ? u.getPassengerId() : who.getName().split(" ")[0]))
                      .append(",\"drop\":").append(str(system.stopName(u.getDropoffStopId())))
                      .append(",\"from\":").append(str(system.stopName(u.getPickupStopId())))
                      .append(",\"state\":").append(str(st))
                      .append(",\"secondsLeft\":").append(Math.max(0, (u.getAskDeadline() - nowMs + 999) / 1000)).append('}');
                }
                sb.append(']');
            }
            // the road the bus drives through its queue, for the map (Dijkstra fills gaps between stops)
            String[] through = new String[q.length + 1];
            int tn = 0;
            if (bus != null) through[tn++] = bus.getCurrentStopId();
            for (int i = 0; i < q.length; i++) through[tn++] = q[i][0];
            sb.append(",\"drivePath\":").append(stopIdArray(system.roadPathThrough(through, tn)));
            sb.append(",\"stopName\":").append(str(bus == null ? "" : system.stopName(bus.getCurrentStopId()))).append('}');
            sendJson(ex, 200, sb.toString());
        } else if (path.equals("/api/driver/noshow-all")) {
            // one tap, only after the camera counted fewer people than booked
            sendJson(ex, 200, "{\"count\":" + system.noShowSuspects(driver) + "}");
        } else if (path.equals("/api/driver/shortcut")) {
            sendJson(ex, 200, "{\"message\":" + str(system.answerShortcut(driver, param(data, "take").equals("1"))) + "}");
        } else if (path.equals("/api/driver/camera")) {
            system.updateOccupancyFromCamera(driver, param(data, "count"));
            LoopBus b = system.findBus(driver.getBusPlate());
            sendJson(ex, 200, "{\"bus\":" + (b == null ? "null" : busJson(b)) + "}");
        } else if (path.equals("/api/driver/gps")) {
            double lat, lon;
            try {
                lat = Double.parseDouble(param(data, "lat"));
                lon = Double.parseDouble(param(data, "lon"));
            } catch (NumberFormatException e) {
                throw new InvalidInputException("GPS position must be numbers.");
            }
            String arrived = system.updateGps(plate, lat, lon);
            sendJson(ex, 200, "{\"arrived\":" + str(arrived) + "}");
        } else {
            sendError(ex, 404, "Unknown API " + path, "NotFound");
        }
    }

    /** Fleet tools every driver can use (a driver can only remove or stop their own bus). */
    private void fleetApi(HttpExchange ex, String path, String data, DriverUser user) throws Exception {
        if (path.equals("/api/fleet/bookings")) {
            StringBuilder sb = new StringBuilder("{\"bookings\":[");
            for (int i = system.getBookingCount() - 1; i >= 0; i--) {
                sb.append(bookingJson(system.getBooking(i)));
                if (i > 0) sb.append(',');
            }
            sb.append("]}");
            sendJson(ex, 200, sb.toString());
        } else if (path.equals("/api/fleet/bus/add")) {
            LoopBus b = system.addBusForDriver(user, param(data, "plate"), param(data, "capacity"), param(data, "route"),
                    param(data, "type"));
            sendJson(ex, 200, "{\"bus\":" + busJson(b) + ",\"myPlate\":" + str(user.getBusPlate()) + "}");
        } else if (path.equals("/api/fleet/bus/remove")) {
            system.removeOwnBus(user, param(data, "plate"));
            sendJson(ex, 200, "{\"ok\":true}");
        } else if (path.equals("/api/fleet/bus/toggle")) {
            sendJson(ex, 200, "{\"status\":" + str(system.toggleOwnService(user, param(data, "plate"))) + "}");
        } else if (path.equals("/api/fleet/report")) {
            sendJson(ex, 200, "{\"report\":" + str(system.buildReport()) + "}");
        } else if (path.equals("/api/fleet/report/save")) {
            String report = system.buildReport();
            String file = fileManager.writeReport(report);
            sendJson(ex, 200, "{\"report\":" + str(report) + ",\"file\":" + str(file) + "}");
        } else if (path.equals("/api/fleet/simulation")) {
            system.setSimulationMode(param(data, "on").equals("1"));
            sendJson(ex, 200, "{\"simulation\":" + system.isSimulationMode() + "}");
        } else if (path.equals("/api/fleet/shortcuts")) {
            system.setShortcutMode(param(data, "on").equals("1"));
            sendJson(ex, 200, "{\"shortcuts\":" + system.isShortcutMode() + "}");
        } else if (path.equals("/api/fleet/demo")) {
            system.setDemoMode(param(data, "on").equals("1"));
            sendJson(ex, 200, "{\"demoMode\":" + system.isDemoMode() + "}");
        } else if (path.equals("/api/fleet/log")) {
            sendJson(ex, 200, "{\"log\":" + stringArray(system.getTripLog(null, 40)) + "}");
        } else if (path.equals("/api/ai/dispatch")) {
            String reply = ai.dispatchAdvisor(user.getUserId());
            sendJson(ex, 200, "{\"reply\":" + str(reply) + ",\"offline\":" + reply.startsWith("[AI offline]") + "}");
        } else {
            sendError(ex, 404, "Unknown API " + path, "NotFound");
        }
    }

    // =====================================================================
    // Sessions (tokens stored in plain arrays)
    // =====================================================================

    private synchronized String newToken(String userId) {
        byte[] b = new byte[24];
        random.nextBytes(b);
        String token = "";
        for (int i = 0; i < b.length; i++) token += String.format("%02x", b[i]);
        if (tokenCount == tokens.length) { // forget the oldest session
            for (int i = 0; i < tokenCount - 1; i++) {
                tokens[i] = tokens[i + 1];
                tokenUsers[i] = tokenUsers[i + 1];
                tokenTimes[i] = tokenTimes[i + 1];
            }
            tokenCount--;
        }
        tokens[tokenCount] = CampusUser.sha256Hex(token);
        tokenUsers[tokenCount] = userId;
        tokenTimes[tokenCount] = System.currentTimeMillis();
        tokenCount++;
        saveSessions();
        return token;
    }

    private synchronized CampusUser currentUser(HttpExchange ex) {
        String token = ex.getRequestHeaders().getFirst("X-Token");
        if (token == null) return null;
        String hash = CampusUser.sha256Hex(token);
        long oldest = System.currentTimeMillis() - SESSION_DAYS * 24L * 3600 * 1000;
        for (int i = 0; i < tokenCount; i++) {
            if (tokens[i].equals(hash)) return tokenTimes[i] < oldest ? null : system.findUser(tokenUsers[i]);
        }
        return null;
    }

    private synchronized void removeToken(String token) {
        if (token == null) return;
        String hash = CampusUser.sha256Hex(token);
        for (int i = 0; i < tokenCount; i++) {
            if (tokens[i].equals(hash)) {
                for (int j = i; j < tokenCount - 1; j++) {
                    tokens[j] = tokens[j + 1];
                    tokenUsers[j] = tokenUsers[j + 1];
                    tokenTimes[j] = tokenTimes[j + 1];
                }
                tokenCount--;
                saveSessions();
                return;
            }
        }
    }

    /** sessions.txt: tokenHash|userId|createdMillis, one line per login (expired ones are dropped). */
    private synchronized void saveSessions() {
        String[] lines = new String[tokenCount];
        for (int i = 0; i < tokenCount; i++) lines[i] = tokens[i] + "|" + tokenUsers[i] + "|" + tokenTimes[i];
        fileManager.writeLines("sessions.txt", lines, tokenCount);
    }

    private synchronized void loadSessions() {
        String[] lines = fileManager.readLines("sessions.txt");
        long oldest = System.currentTimeMillis() - SESSION_DAYS * 24L * 3600 * 1000;
        for (int i = 0; i < lines.length && tokenCount < tokens.length; i++) {
            String[] p = lines[i].split("\\|");
            try {
                long time = Long.parseLong(p[2]);
                if (p.length < 3 || time < oldest || system.findUser(p[1]) == null) continue;
                tokens[tokenCount] = p[0];
                tokenUsers[tokenCount] = p[1];
                tokenTimes[tokenCount] = time;
                tokenCount++;
            } catch (RuntimeException e) {
                // skip a damaged line
            }
        }
    }

    // =====================================================================
    // JSON building (by hand)
    // =====================================================================

    private static String str(String s) {
        return s == null ? "null" : "\"" + AIHelper.escapeJson(s) + "\"";
    }

    private static String stringArray(String[] items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(str(items[i]));
        }
        return sb.append(']').toString();
    }

    private String loginJson(CampusUser u) {
        return "{\"token\":" + str(newToken(u.getUserId())) + ",\"user\":" + userJson(u) + "}";
    }

    private String userJson(CampusUser u) {
        String extra = "";
        if (u instanceof StudentUser) extra = ",\"matric\":" + str(((StudentUser) u).getMatricNo());
        if (u instanceof DriverUser) extra = ",\"plate\":" + str(((DriverUser) u).getBusPlate());
        String[] menu = u.getMenuOptions();
        return "{\"id\":" + str(u.getUserId()) + ",\"name\":" + str(u.getName()) + ",\"role\":" + str(u.getRole())
                + ",\"title\":" + str(u.getDashboardTitle()) + ",\"menu\":" + stringArray(menu) + extra + "}";
    }

    private String busJson(LoopBus b) {
        BusStop s = system.findStop(b.getCurrentStopId());
        boolean live = b.isGpsLive();
        double lat = live ? b.getGpsLat() : (s == null ? 0 : s.getLatitude());
        double lon = live ? b.getGpsLon() : (s == null ? 0 : s.getLongitude());
        return "{\"id\":" + str(b.getBusId()) + ",\"plate\":" + str(b.getPlateNumber())
                + ",\"capacity\":" + b.getCapacity() + ",\"onboard\":" + b.getOnboard() + ",\"reserved\":" + b.getReserved()
                + ",\"free\":" + b.getFreeSeats() + ",\"load\":" + b.getLoadPercent() + ",\"full\":" + b.isFull()
                + ",\"status\":" + str(b.getStatus()) + ",\"route\":" + str(b.getRouteCode()) + ",\"type\":" + str(b.getBusType())
                + ",\"stopId\":" + str(b.getCurrentStopId())
                + ",\"stopName\":" + str(system.stopName(b.getCurrentStopId()))
                + ",\"leg\":" + stringArray(b.getLastLeg())
                + ",\"lat\":" + lat + ",\"lon\":" + lon + ",\"gpsLive\":" + live
                + ",\"activeBookings\":" + system.countActiveBookings(b.getPlateNumber())
                + ",\"cctv\":" + (b.getCctvCount() < 0 ? "null" : "{\"camera\":" + b.getCctvCount() + ",\"tally\":"
                        + b.getTallyCount() + ",\"diff\":" + b.getCctvDifference() + ",\"time\":" + str(b.getCctvTime())
                        + ",\"mismatch\":" + system.cctvMismatch(b) + "}") + "}";
    }

    private String bookingJson(Booking bk) {
        CampusUser p = system.findUser(bk.getPassengerId());
        Route r = system.tripPath(bk);
        LoopBus bus = system.findBus(bk.getBusPlate());
        StringBuilder route = new StringBuilder("[");
        int busAt = -1;                    // on board: where the bus is now along the trip's stop list
        if (r != null) {
            for (int i = 0; i < r.getLength(); i++) {
                String sid = system.getStop(r.getStopIndex(i)).getStopId();
                if (i > 0) route.append(',');
                route.append(str(sid));
                if (busAt < 0 && bus != null && bk.getStatus().equals("BOARDED") && sid.equals(bus.getCurrentStopId())) busAt = i;
            }
        }
        route.append(']');
        return "{\"id\":" + str(bk.getBookingId()) + ",\"passengerId\":" + str(bk.getPassengerId())
                + ",\"passengerName\":" + str(p == null ? bk.getPassengerId() : p.getName())
                + ",\"pickupId\":" + str(bk.getPickupStopId()) + ",\"pickupName\":" + str(system.stopName(bk.getPickupStopId()))
                + ",\"dropoffId\":" + str(bk.getDropoffStopId()) + ",\"dropoffName\":" + str(system.stopName(bk.getDropoffStopId()))
                + ",\"plate\":" + str(bk.getBusPlate()) + ",\"line\":" + str(bus == null ? "" : bus.getRouteCode())
                + ",\"status\":" + str(bk.getStatus())
                + ",\"eta\":" + bk.getEtaMinutes() + ",\"liveEta\":" + system.liveEtaMinutes(bk)
                + ",\"createdAt\":" + str(bk.getCreatedAt()) + ",\"note\":" + str(bk.getNote())
                + ",\"route\":" + route + ",\"busAt\":" + busAt + ",\"routeKm\":" + (r == null ? 0 : Math.round(r.getTotalKm() * 10) / 10.0)
                + ",\"routeMin\":" + system.etaMinutes(bus, r) + ",\"stopsAway\":" + stopsAway(bk, bus)
                + ",\"lines\":" + str(system.routesServing(bk.getPickupStopId(), bk.getDropoffStopId()))
                + ",\"checkIn\":" + str(bk.getCheckIn()) + ",\"canCheckIn\":" + system.checkInOpen(bk)
                + ",\"otherBus\":" + otherBusJson(system.otherBusAtPickup(bk))
                + ",\"unconfirmed\":" + bk.isUnconfirmed() + ",\"ask\":" + str(bk.getAskType())
                + ",\"beBy\":" + str(TransitSystem.clockText(bk.getBeBy())) + ",\"early\":" + bk.getEarlyCount()
                + rangeJson(bk)
                + ",\"askLeft\":" + Math.max(0, (bk.getAskDeadline() - System.currentTimeMillis() + 999) / 1000)
                + ",\"next\":" + legJson(system.findBooking(bk.getNextLeg()))
                + ",\"prev\":" + legJson(system.previousLeg(bk)) + "}";
    }

    /** ,"arriveFrom":"10:36","arriveTo":"10:42": the bus with every shortcut / along the loop, while waiting. */
    private String rangeJson(Booking bk) {
        StringBuilder sb = new StringBuilder();
        int[] range = system.arrivalRange(bk);
        long now = System.currentTimeMillis();
        if (range != null && range[0] >= 0)
            sb.append(",\"arriveFrom\":").append(str(TransitSystem.clockText(now + range[0] * 60000L)))
              .append(",\"arriveTo\":").append(str(TransitSystem.clockText(now + range[1] * 60000L)));
        return sb.toString();
    }

    /** {"plate":..., "line":...} of a bus that is not the passenger's, or null. */
    private String otherBusJson(LoopBus b) {
        return b == null ? "null" : "{\"plate\":" + str(b.getPlateNumber()) + ",\"line\":" + str(b.getRouteCode()) + "}";
    }

    /** [{"id":"BK1002","name":"Ahmad"}, ...]: booking ID and first name only, for the driver's boarding list. */
    private String riderList(Booking[] list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.length; i++) {
            CampusUser u = system.findUser(list[i].getPassengerId());
            String first = u == null ? list[i].getPassengerId() : u.getName().split(" ")[0];
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(str(list[i].getBookingId())).append(",\"name\":").append(str(first))
              .append(",\"checkIn\":").append(str(list[i].getCheckIn()))
              .append(",\"metres\":").append(list[i].getDistanceMetres()).append('}');
        }
        return sb.append(']').toString();
    }

    /** Short summary of the other leg of a trip with a change of bus. */
    private String legJson(Booking leg) {
        if (leg == null) return "null";
        LoopBus bus = system.findBus(leg.getBusPlate());
        return "{\"id\":" + str(leg.getBookingId()) + ",\"status\":" + str(leg.getStatus())
                + ",\"pickupName\":" + str(system.stopName(leg.getPickupStopId()))
                + ",\"dropoffName\":" + str(system.stopName(leg.getDropoffStopId()))
                + ",\"plate\":" + str(leg.getBusPlate()) + ",\"line\":" + str(bus == null ? "" : bus.getRouteCode())
                + ",\"lines\":" + str(system.routesServing(leg.getPickupStopId(), leg.getDropoffStopId())) + "}";
    }

    /** How many stops the bus still has to pass before the pickup (CONFIRMED) or drop-off (BOARDED); -1 if unknown. */
    private int stopsAway(Booking bk, LoopBus bus) {
        if (bus == null || !bk.isActive()) return -1;
        String target = Booking.CONFIRMED.equals(bk.getStatus()) ? bk.getPickupStopId() : bk.getDropoffStopId();
        Route path = system.drivePath(bus, target);
        return path == null ? -1 : path.getLength() - 1;
    }

    /** The stop IDs of a path as a JSON array. */
    private String stopIdArray(Route r) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < r.getLength(); i++) {
            if (i > 0) sb.append(',');
            sb.append(str(system.getStop(r.getStopIndex(i)).getStopId()));
        }
        return sb.append(']').toString();
    }

    /** The shortcut advisory for the driver's next stop, or null. */
    private String offerJson(LoopBus bus, Route[] offer) {
        if (offer == null) return "null";
        Route along = offer[0], shortWay = offer[1];
        return "{\"routeKm\":" + Math.round(along.getTotalKm() * 10) / 10.0
                + ",\"shortKm\":" + Math.round(shortWay.getTotalKm() * 10) / 10.0
                + ",\"savedKm\":" + Math.round((along.getTotalKm() - shortWay.getTotalKm()) * 10) / 10.0
                + ",\"savedMin\":" + Math.max(0, system.etaMinutes(bus, along) - system.etaMinutes(bus, shortWay))
                + ",\"skips\":" + along.getStopsPassed()
                + ",\"via\":" + viaJson(shortWay)
                + ",\"shortPath\":" + stopIdArray(shortWay) + ",\"routePath\":" + stopIdArray(along) + "}";
    }

    /** Names of the stops a path passes (not the first or last), as a JSON array. */
    private String viaJson(Route r) {
        StringBuilder sb = new StringBuilder("[");
        for (int j = 1; j < r.getLength() - 1; j++) {
            if (j > 1) sb.append(',');
            sb.append(str(system.getStop(r.getStopIndex(j)).getName()));
        }
        return sb.append(']').toString();
    }

    private String stateJson() {
        StringBuilder sb = new StringBuilder("{\"stops\":[");
        int n = system.getStopCount();
        for (int i = 0; i < n; i++) {
            BusStop s = system.getStop(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(str(s.getStopId())).append(",\"name\":").append(str(s.getName()))
              .append(",\"lat\":").append(s.getLatitude()).append(",\"lon\":").append(s.getLongitude())
              .append(",\"waiting\":").append(system.waitingAt(s.getStopId())).append('}');
        }
        sb.append("],\"roads\":[");
        boolean first = true;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                double km = system.getDistance(i, j);
                if (km > 0) {
                    if (!first) sb.append(',');
                    sb.append('[').append(str(system.getStop(i).getStopId())).append(',')
                      .append(str(system.getStop(j).getStopId())).append(',').append(km).append(']');
                    first = false;
                }
            }
        }
        sb.append("],\"buses\":[");
        for (int i = 0; i < system.getBusCount(); i++) {
            if (i > 0) sb.append(',');
            sb.append(busJson(system.getBus(i)));
        }
        sb.append("],\"routes\":[");
        for (int i = 0; i < system.getRouteCount(); i++) {
            ShuttleRoute r = system.getShuttleRoute(i);
            if (i > 0) sb.append(',');
            sb.append("{\"code\":").append(str(r.getCode())).append(",\"name\":").append(str(r.getName())).append(",\"stops\":[");
            for (int j = 0; j < r.getStopCount(); j++) sb.append(j > 0 ? "," : "").append(str(r.getStopId(j)));
            // loop info: lap length and time, buses running, time between buses, next bus at each stop
            sb.append("],\"nextBus\":[");
            for (int j = 0; j < r.getStopCount(); j++) sb.append(j > 0 ? "," : "").append(system.nextBusMinutes(r, r.getStopId(j)));
            sb.append("],\"nextBusSeats\":[");   // free seats on that next bus, -1 if no bus runs
            for (int j = 0; j < r.getStopCount(); j++) {
                LoopBus nb = system.nextBusAt(r, r.getStopId(j));
                sb.append(j > 0 ? "," : "").append(nb == null ? -1 : nb.getFreeSeats());
            }
            String[] lap = new String[r.getStopCount() + 1];
            for (int j = 0; j < r.getStopCount(); j++) lap[j] = r.getStopId(j);
            lap[r.getStopCount()] = r.getStopId(0);
            sb.append("],\"drawPath\":").append(stopIdArray(system.roadPathThrough(lap, lap.length)));
            sb.append(",\"lapKm\":").append(Math.round(system.lapKm(r) * 10) / 10.0)
              .append(",\"lapMin\":").append(system.lapMinutes(r))
              .append(",\"buses\":").append(system.activeBusesOn(r))
              .append(",\"headway\":").append(system.headwayMinutes(r)).append('}');
        }
        String[] service = system.serviceStatus();
        java.time.LocalDateTime clock = system.clock();
        sb.append("],\"service\":{\"state\":").append(str(service[0])).append(",\"message\":").append(str(service[1]))
          .append(",\"demoMode\":").append(system.isDemoMode())
          .append(",\"simulation\":").append(system.isSimulationMode())
          .append(",\"shortcuts\":").append(system.isShortcutMode())
          .append(",\"friday\":").append(str(system.fridayReminder()))
          .append(",\"isFriday\":").append(clock.getDayOfWeek() == java.time.DayOfWeek.FRIDAY)
          .append(",\"clock\":").append(str(clock.toString().substring(0, 16))).append('}');
        double fuel = system.getFuelSaved();
        sb.append(",\"forecast\":").append(stringArray(system.demandForecast()));
        sb.append(",\"stats\":{\"stopsSkipped\":").append(system.getStopsSkipped())
          .append(",\"kmSaved\":").append(Math.round(system.getKmSaved() * 10) / 10.0)
          .append(",\"avgWait\":").append(Math.round(system.getAverageWait() * 10) / 10.0)
          .append(",\"avgRide\":").append(Math.round(system.getAverageRide() * 10) / 10.0)
          .append(",\"fixedRide\":").append(Math.round(system.getAverageFixedRide() * 10) / 10.0)
          .append(",\"fixedWait\":").append(TransitSystem.FIXED_SCHEDULE_WAIT)
          .append(",\"waitCount\":").append(system.getWaitCount())
          .append(",\"tripsCompleted\":").append(system.getTripsCompleted())
          .append(",\"fuelSaved\":").append(Math.round(fuel * 100) / 100.0)
          .append(",\"co2Saved\":").append(Math.round(fuel * TransitSystem.CO2_PER_LITRE_KG * 100) / 100.0)
          .append(",\"confirmed\":").append(system.countBookings(Booking.CONFIRMED))
          .append(",\"boarded\":").append(system.countBookings(Booking.BOARDED))
          .append(",\"completed\":").append(system.countBookings(Booking.COMPLETED))
          .append(",\"cancelled\":").append(system.countBookings(Booking.CANCELLED))
          .append("}}");
        return sb.toString();
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    /** Reads one value from form data like "a=1&b=2". */
    private static String param(String data, String name) {
        if (data == null || data.isEmpty()) return "";
        String[] pairs = data.split("&");
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            String key = eq < 0 ? pairs[i] : pairs[i].substring(0, eq);
            if (decode(key).equals(name)) return eq < 0 ? "" : decode(pairs[i].substring(eq + 1));
        }
        return "";
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    /** "BusFullException" -> "Bus Full". */
    static String titleFor(String className) {
        String base = className.endsWith("Exception") ? className.substring(0, className.length() - 9) : className;
        if (base.startsWith("AI")) base = "AI " + base.substring(2);
        return base.replaceAll("([a-z])([A-Z])", "$1 $2");
    }

    private void sendError(HttpExchange ex, int code, String message, Exception e) throws IOException {
        sendError(ex, code, message, e.getClass().getSimpleName());
    }

    private void sendError(HttpExchange ex, int code, String message, String type) throws IOException {
        sendJson(ex, code, "{\"error\":" + str(message) + ",\"type\":" + str(type) + ",\"title\":" + str(titleFor(type)) + "}");
    }

    private void sendJson(HttpExchange ex, int code, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sendText(HttpExchange ex, int code, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
