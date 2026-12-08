package smarttransit;

import java.io.IOException;
import java.util.Scanner;

/**
 * Scanner-based text menu. After login it shows user.getMenuOptions() for the
 * logged-in role, so one loop serves passengers, drivers and admins (polymorphism).
 */
public class ConsoleMenu {
    private TransitSystem system;
    private AIFeatures ai;
    private FileManager fileManager;
    private Scanner in;

    public ConsoleMenu(TransitSystem system, AIFeatures ai, FileManager fileManager, Scanner in) {
        this.system = system;
        this.ai = ai;
        this.fileManager = fileManager;
        this.in = in;
    }

    public void run() {
        while (true) {
            System.out.println("\n=== NextStop - Text Menu ===");
            System.out.print("User ID (blank to go back): ");
            String id = in.nextLine().trim();
            if (id.isEmpty()) return;
            System.out.print("Password: ");
            String pw = in.nextLine();
            CampusUser user;
            try {
                user = system.login(id, pw);
            } catch (AuthenticationException e) {
                System.out.println("Login failed: " + e.getMessage());
                continue;
            }
            userLoop(user);
        }
    }

    private void userLoop(CampusUser user) {
        while (true) {
            System.out.println("\n--- " + user.getDashboardTitle() + " (" + user.getName() + ") ---");
            String[] options = user.getMenuOptions();
            for (int i = 0; i < options.length; i++) System.out.println((i + 1) + ". " + options[i]);
            System.out.println("0. Log out");
            System.out.print("Choose: ");
            int choice = readInt();
            if (choice == 0) return;
            if (choice < 1 || choice > options.length) {
                System.out.println("Please choose 0-" + options.length + ".");
                continue;
            }
            if (user instanceof StudentUser) passengerAction(user, choice);
            else driverAction((DriverUser) user, choice);
        }
    }

    private int readInt() {
        String line = in.nextLine().trim();
        try {
            return Integer.parseInt(line);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---------------- passenger ----------------
    private void passengerAction(CampusUser user, int choice) {
        switch (choice) {
            case 1:
                printStops();
                printRoutes();
                printFleet();
                break;
            case 2:
                printStops();
                System.out.print("Pickup stop ID: ");
                String pickup = in.nextLine().trim();
                System.out.print("Dropoff stop ID: ");
                String dropoff = in.nextLine().trim();
                try {
                    Booking bk = system.bookRide(user.getUserId(), pickup, dropoff);
                    System.out.println("Booked! " + system.describeBooking(bk));
                } catch (BusFullException e) {
                    System.out.println("Bus Full: " + e.getMessage());
                } catch (InvalidStopSelectionException e) {
                    System.out.println("Invalid Stop Selection: " + e.getMessage());
                } catch (DuplicateBookingException e) {
                    System.out.println("Duplicate Booking: " + e.getMessage());
                } catch (ServiceUnavailableException e) {
                    System.out.println("Service Unavailable: " + e.getMessage());
                }
                break;
            case 3:
                Booking bk = system.getLatestBooking(user.getUserId());
                System.out.println(system.describeBooking(bk));
                if (bk != null) {
                    Route r = system.tripPath(bk);
                    if (r != null) System.out.println("Route: " + r.describe(system));
                }
                break;
            case 4:
                try {
                    Booking c = system.cancelBooking(user.getUserId());
                    System.out.println("Booking " + c.getBookingId() + " cancelled.");
                } catch (InvalidInputException e) {
                    System.out.println("Cannot cancel: " + e.getMessage());
                }
                break;
            case 7:
                printFleet();
                try {
                    System.out.print("Bus plate (on the bus): ");
                    String plate = in.nextLine().trim();
                    System.out.print("Drop-off stop ID: ");
                    String drop = in.nextLine().trim();
                    Booking ob = system.registerOnBoard(user.getUserId(), plate, drop);
                    System.out.println("Thanks! " + system.describeBooking(ob));
                } catch (InvalidInputException | InvalidStopSelectionException | DuplicateBookingException e) {
                    System.out.println("Cannot register: " + e.getMessage());
                }
                break;
            case 6:
                printStops();
                try {
                    System.out.print("Stop A ID: ");
                    String a = in.nextLine().trim();
                    System.out.print("Minutes to walk to stop A: ");
                    String wa = in.nextLine().trim();
                    System.out.print("Stop B ID: ");
                    String b = in.nextLine().trim();
                    System.out.print("Minutes to walk to stop B: ");
                    String wb = in.nextLine().trim();
                    System.out.print("Destination stop ID: ");
                    String d = in.nextLine().trim();
                    StopOption[] r = system.compareStops(a, wa, b, wb, d);
                    printOption(r[0], r[2]);
                    printOption(r[1], r[2]);
                    System.out.println(r[2] == null ? "No bus with a free seat right now."
                            : "Best: walk to " + system.stopName(r[2].getStopId()) + ".");
                } catch (InvalidStopSelectionException | InvalidInputException e) {
                    System.out.println("Cannot compare: " + e.getMessage());
                }
                break;
            case 5:
                System.out.print("Your question: ");
                String q = in.nextLine();
                System.out.println("Thinking...");
                System.out.println(ai.commuterAssistant(user.getUserId(), q));
                break;
        }
    }

    // ---------------- driver (drivers also run the fleet) ----------------
    private void driverAction(DriverUser driver, int choice) {
        String plate = driver.getBusPlate();
        try {
            switch (choice) {
                case 1:
                    LoopBus b = system.findBus(plate);
                    if (b == null) {
                        System.out.println("Your bus " + plate + " is not in the fleet.");
                        return;
                    }
                    System.out.println("Bus " + plate + " (route " + b.getRouteCode() + ") at " + system.stopName(b.getCurrentStopId())
                            + ", on board " + b.getOnboard() + ", reserved " + b.getReserved() + ", capacity " + b.getCapacity());
                    String[][] q = system.getDriverQueue(plate);
                    if (q.length == 0) System.out.println("No required stops.");
                    for (int i = 0; i < q.length; i++) {
                        System.out.printf("%2d. %-10s %-30s pick up %s, drop off %s%n", i + 1, q[i][2].replace("_", ": "),
                                q[i][1], q[i][3], q[i][4]);
                    }
                    break;
                case 2:
                    Route[] offer = system.shortcutOffer(system.findBus(plate));   // shortcut advisory
                    if (offer != null) {
                        System.out.printf("Shortcut available: %.1f km by the shortest road instead of %.1f km on the route"
                                + " (%d empty stop(s) missed). Take it? (y/n): ", offer[1].getTotalKm(), offer[0].getTotalKm(),
                                offer[0].getStopsPassed());
                        System.out.println(system.answerShortcut(driver, in.nextLine().trim().equalsIgnoreCase("y")));
                    }
                    System.out.println(system.driveToNextStop(plate));
                    break;
                case 3:
                    System.out.println("Your bus is now " + system.toggleOwnService(driver, plate) + ".");
                    break;
                case 4:
                    printFleet();
                    break;
                case 5:
                    System.out.print("New bus plate: ");
                    String newPlate = in.nextLine();
                    System.out.print("Capacity: ");
                    String cap = in.nextLine();
                    printRoutes();
                    System.out.print("Loop (A = from UM Central towards KK3, B = from UM Central towards KK9): ");
                    String routeCode = in.nextLine();
                    System.out.print("Bus type (STANDARD or EXPRESS): ");
                    String busType = in.nextLine();
                    LoopBus added = system.addBusForDriver(driver, newPlate, cap, routeCode, busType);
                    System.out.println("Added " + added.getBusId() + " " + added.getPlateNumber()
                            + (driver.getBusPlate().equals(added.getPlateNumber()) ? " - it is now your bus." : "."));
                    break;
                case 6:
                    System.out.print("Type your plate (" + plate + ") to confirm removing your bus: ");
                    system.removeOwnBus(driver, in.nextLine().trim());
                    System.out.println("Your bus was removed.");
                    break;
                case 7:
                    printBookings();
                    break;
                case 8:
                    String report = system.buildReport();
                    System.out.println(report);
                    System.out.println("Saved to " + fileManager.writeReport(report));
                    break;
                case 9:
                    System.out.println("Thinking...");
                    System.out.println(ai.dispatchAdvisor(driver.getUserId()));
                    break;
                case 10:
                    system.setDemoMode(!system.isDemoMode());
                    System.out.println("Demo mode is now " + (system.isDemoMode() ? "ON (bookings allowed any time)." : "OFF (real service hours)."));
                    break;
                case 11:
                    system.setShortcutMode(!system.isShortcutMode());
                    System.out.println("Shortcut advisories are now " + (system.isShortcutMode()
                            ? "ON (drivers are offered shortcuts that save at least 1 km)." : "OFF (buses always follow their route)."));
                    break;
            }
        } catch (InvalidInputException e) {
            System.out.println("Invalid input: " + e.getMessage());
        } catch (IOException e) {
            System.out.println("Could not save report: " + e.getMessage());
        }
    }

    private void printOption(StopOption o, StopOption best) {
        String name = system.stopName(o.getStopId());
        if (!o.hasBus()) {
            System.out.println("  " + name + ": no bus with a free seat can be caught.");
            return;
        }
        System.out.println("  " + name + (o == best ? "  <== BEST" : "") + ": bus " + o.getPlate() + " (" + o.getLoopCode()
                + "), walk " + o.getWalkMinutes() + " min, wait " + o.getWaitAtStop() + " min, ride " + o.getRideMinutes()
                + " min, arrive in about " + o.getArriveMinutes() + " min, " + o.getFreeSeats() + " free seats");
    }

    // ---------------- shared printing ----------------
    private void printStops() {
        System.out.println("Stops:");
        for (int i = 0; i < system.getStopCount(); i++) {
            BusStop s = system.getStop(i);
            int w = system.waitingAt(s.getStopId());
            System.out.println("  " + s.getStopId() + "  " + s.getName() + (w > 0 ? "  (" + w + " waiting)" : ""));
        }
    }

    private void printRoutes() {
        String[] service = system.serviceStatus();
        System.out.println("Campus loop (" + service[1] + (system.isDemoMode() ? " Demo mode is on." : "") + "):");
        for (int i = 0; i < system.getRouteCount(); i++) {
            ShuttleRoute r = system.getShuttleRoute(i);
            String line = "  " + r.getCode() + ": ";
            for (int j = 0; j < r.getStopCount(); j++) line += (j > 0 ? " -> " : "") + system.stopName(r.getStopId(j));
            System.out.println(line);
            System.out.println("      " + system.loopInfo(r));
        }
        String friday = system.fridayReminder();
        if (friday != null) System.out.println("  * " + friday);
    }

    private void printFleet() {
        System.out.println("Fleet:");
        for (int i = 0; i < system.getBusCount(); i++) {
            LoopBus b = system.getBus(i);
            System.out.printf("  %-4s %-10s %-3s %-15s at %-30s on board %2d  reserved %2d  free %2d / %2d%s%n",
                    b.getBusId(), b.getPlateNumber(), b.getRouteCode(), b.getStatus(), system.stopName(b.getCurrentStopId()),
                    b.getOnboard(), b.getReserved(), b.getFreeSeats(), b.getCapacity(), b.isFull() ? "  FULL" : "");
        }
    }

    private void printBookings() {
        System.out.println("Bookings:");
        for (int i = 0; i < system.getBookingCount(); i++) {
            Booking bk = system.getBooking(i);
            System.out.printf("  %-7s %-5s %-24s -> %-24s %-9s %-10s %s%n", bk.getBookingId(), bk.getPassengerId(),
                    system.stopName(bk.getPickupStopId()), system.stopName(bk.getDropoffStopId()), bk.getBusPlate(),
                    bk.getStatus(), bk.getNote());
        }
    }
}
