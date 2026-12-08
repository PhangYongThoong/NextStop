package smarttransit;

/**
 * The two AI features. Each one builds a prompt from live TransitSystem data,
 * calls AIHelper, and if the AI is unavailable (AIServiceException) shows a
 * rule-based answer instead. Every reply is logged to ai_log.txt.
 */
public class AIFeatures {
    private TransitSystem system;
    private FileManager fileManager;

    public AIFeatures(TransitSystem system, FileManager fileManager) {
        this.system = system;
        this.fileManager = fileManager;
    }

    // =====================================================================
    // 1. AI Commuter Assistant (passengers)
    // =====================================================================

    public String commuterAssistant(String passengerId, String question) {
        if (question == null || question.trim().isEmpty()) return "Please type a question.";
        question = question.trim();
        Booking bk = system.getActiveBooking(passengerId);
        String prompt = "Campus stops:\n" + system.describeStops()
                + "\nCampus loop, two directions (buses circulate continuously but skip stops with no demand):\n" + system.describeRoutes()
                + "\nShuttle fleet right now:\n" + system.describeFleet()
                + "\nThis passenger: " + system.describeBooking(bk)
                + "\n\nPassenger's question: " + question;
        String reply;
        try {
            reply = AIHelper.ask(prompt);
        } catch (AIServiceException e) {
            reply = "[AI offline] (" + e.getMessage() + ") " + commuterFallback(passengerId, question);
        }
        if (fileManager != null) fileManager.appendAiLog("COMMUTER_ASSISTANT", passengerId, question, reply);
        return reply;
    }

    /** Rule-based answer: finds stop names in the question and suggests a route and bus. */
    private String commuterFallback(String passengerId, String question) {
        String answer = "";
        int[] found = findStopsInText(question);
        if (found[0] >= 0 && found[1] >= 0) {
            // "to FSKTM from the Main Gate": the stop after "from" is the start
            String lower = question.toLowerCase();
            int fromAt = lower.indexOf("from ");
            int firstAt = matchPosition(lower, system.getStop(found[0]));
            int secondAt = matchPosition(lower, system.getStop(found[1]));
            if (fromAt >= 0 && firstAt < fromAt && fromAt < secondAt) {
                int t = found[0];
                found[0] = found[1];
                found[1] = t;
            }
            String a = system.getStop(found[0]).getStopId();
            String b = system.getStop(found[1]).getStopId();
            String serving = system.routesServing(a, b);
            if (serving.isEmpty()) {
                answer += "No loop goes from " + system.getStop(found[0]).getName() + " to "
                        + system.getStop(found[1]).getName() + ". ";
            } else {
                // both directions serve every stop: suggest the shorter ride
                ShuttleRoute best = null;
                Route bestRide = null;
                String[] codes = serving.split(",");
                for (int i = 0; i < codes.length; i++) {
                    ShuttleRoute line = system.findShuttleRoute(codes[i].trim());
                    Route r = line == null ? null : system.loopPath(line, a, b);
                    if (r != null && (bestRide == null || r.getTotalKm() < bestRide.getTotalKm())) { best = line; bestRide = r; }
                }
                if (best != null) {
                    int at = best.indexOf(a);
                    String towards = system.stopName(best.getStopId((at + 1) % best.getStopCount()));
                    answer += "Bus " + best.getCode() + " (towards " + towards + ") is the shorter ride: " + bestRide.describe(system)
                            + String.format(" (%.1f km, about %d min). ", bestRide.getTotalKm(), system.etaMinutes(bestRide));
                    int wait = system.nextBusMinutes(best, a);
                    answer += wait < 0 ? "No bus is running on it right now. " : "Next bus at your stop in about " + wait + " min. ";
                }
                answer += "Book in the app and the system picks the bus that gets you there soonest. ";
            }
        }
        Booking bk = system.getActiveBooking(passengerId);
        if (bk != null) {
            answer += "Your booking " + bk.getBookingId() + " is " + bk.getStatus() + " on bus " + bk.getBusPlate()
                    + " from " + system.stopName(bk.getPickupStopId()) + " to " + system.stopName(bk.getDropoffStopId())
                    + ". ";
        } else {
            answer += "You have no active booking. Choose a pickup and dropoff and press Book. ";
        }
        LoopBus best = system.busWithMostFreeSeats();
        if (best != null) answer += "Bus with most free seats: " + best.getPlateNumber() + " (" + best.getFreeSeats() + " seats). ";
        String[] service = system.serviceStatus();
        if (!service[0].equals("OPEN")) answer += service[1];
        String friday = system.fridayReminder();
        if (friday != null && service[0].equals("OPEN")) answer += friday;
        return answer.trim();
    }

    /** Returns up to two stop indexes whose names appear in the text, in the order they appear. */
    private int[] findStopsInText(String text) {
        String lower = text.toLowerCase();
        int[] result = { -1, -1 };
        int[] position = { Integer.MAX_VALUE, Integer.MAX_VALUE };
        for (int i = 0; i < system.getStopCount(); i++) {
            BusStop s = system.getStop(i);
            int at = matchPosition(lower, s);
            if (at < 0) continue;
            if (at < position[0]) {
                result[1] = result[0]; position[1] = position[0];
                result[0] = i; position[0] = at;
            } else if (at < position[1] && i != result[0]) {
                result[1] = i; position[1] = at;
            }
        }
        return result;
    }

    /** Position of a stop's name (or a key word from it, like "FSKTM") in the text, or -1. */
    private int matchPosition(String lower, BusStop s) {
        String name = s.getName().toLowerCase();
        int at = lower.indexOf(name);
        if (at >= 0) return at;
        // try each word of 4+ letters, plus words in brackets
        String[] words = name.replace("(", " ").replace(")", " ").split(" ");
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (w.matches("kk\\d+")) {                 // KK3, KK12 ... must match as a whole word
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + w + "\\b").matcher(lower);
                if (m.find()) return m.start();
                continue;
            }
            if (w.length() >= 4 && !w.equals("academy") && !w.equals("studies") && !w.equals("station") && !w.equals("faculty") && !w.equals("kolej") && !w.equals("centre")
                    && !w.equals("main") && !w.equals("pusat")) {
                at = lower.indexOf(w);
                if (at >= 0) return at;
            }
        }
        return -1;
    }

    // =====================================================================
    // 2. AI Dispatch Advisor (drivers)
    // =====================================================================

    public String dispatchAdvisor(String driverId) {
        String prompt = "You advise the UM shuttle drivers, who run the fleet together. Here is the live fleet:\n" + system.describeFleet()
                + "\nCampus loop and service status:\n" + system.describeRoutes()
                + "\nStops (with waiting passengers):\n" + system.describeStops()
                + "\nRoute efficiency report:\n" + system.buildReport()
                + "\nGive exactly three numbered dispatch actions the office should take now, one line each.";
        String reply;
        try {
            reply = AIHelper.ask(prompt);
        } catch (AIServiceException e) {
            reply = "[AI offline] (" + e.getMessage() + ")\n" + dispatchFallback();
        }
        if (fileManager != null) fileManager.appendAiLog("DISPATCH_ADVISOR", driverId, "Three dispatch actions for the current fleet", reply);
        return reply;
    }

    /** Rule-based dispatch advice. */
    private String dispatchFallback() {
        String[] tips = new String[3];
        int n = 0;

        // 1. the busiest stop gets the bus with most free seats
        String busiestStop = null;
        int most = 0;
        for (int i = 0; i < system.getStopCount(); i++) {
            int w = system.waitingAt(system.getStop(i).getStopId());
            if (w > most) { most = w; busiestStop = system.getStop(i).getName(); }
        }
        LoopBus free = system.busWithMostFreeSeats();
        if (busiestStop != null && free != null)
            tips[n++] = "Send " + free.getPlateNumber() + " (" + free.getFreeSeats() + " free seats) towards "
                    + busiestStop + ", where " + most + " passenger(s) are waiting.";

        // 2. full buses
        LoopBus fullest = null;
        LoopBus outOfService = null;
        for (int i = 0; i < system.getBusCount(); i++) {
            LoopBus b = system.getBus(i);
            if (b.isActive() && (fullest == null || b.getLoadPercent() > fullest.getLoadPercent())) fullest = b;
            if (!b.isActive() && outOfService == null) outOfService = b;
        }
        if (fullest != null && fullest.getLoadPercent() >= 90) {
            if (outOfService != null)
                tips[n++] = fullest.getPlateNumber() + " is " + fullest.getLoadPercent() + "% full. Put "
                        + outOfService.getPlateNumber() + " back into service to share the load.";
            else
                tips[n++] = fullest.getPlateNumber() + " is " + fullest.getLoadPercent()
                        + "% full. Let it finish its drop-offs before taking new bookings.";
        }

        // 3. CCTV cross-check and demand forecast
        for (int i = 0; i < system.getBusCount() && n < 3; i++) {
            LoopBus b = system.getBus(i);
            if (system.cctvMismatch(b))
                tips[n++] = b.getPlateNumber() + ": camera count " + b.getCctvCount() + " does not match the boarding tally "
                        + b.getTallyCount() + ". Ask the driver to check for riders without a booking.";
        }
        String[] forecast = system.demandForecast();
        if (n < 3 && forecast.length > 0 && !forecast[0].startsWith("No peak")) tips[n++] = forecast[0];

        // 4. efficiency
        if (n < 3)
            tips[n++] = "Dynamic routing has skipped " + system.getStopsSkipped() + " empty stop(s) so far" + String.format(" and shortcuts saved %.1f km", system.getKmSaved()) + ". Keep drivers on the STOP/SKIP queue.";
        if (n < 3)
            tips[n++] = "Check the CCTV counts every few minutes so the capacity lock reflects real occupancy.";
        if (n < 3)
            tips[n++] = "Save the route report at the end of the day for the transport office records.";

        String text = "";
        for (int i = 0; i < n; i++) text += (i + 1) + ". " + tips[i] + "\n";
        return text.trim();
    }
}
