package nextstop;

import java.util.Scanner;

/**
 * Console menu for NextStop (Member 1 core).
 * Members 2-4: add your dispatch / simulation / report options in the switch below.
 */
public class NextStopApp {
    private DataStorageManager storage;
    private FileManager fileManager;
    private Scanner input;

    public NextStopApp() {
        storage = new DataStorageManager();
        fileManager = new FileManager();
        input = new Scanner(System.in);
    }

    public void run() {
        try {
            fileManager.loadAll(storage);
        } catch (Exception e) {
            System.out.println("Could not load data files: " + e.getMessage());
            return;
        }

        System.out.println("=========================================");
        System.out.println("  Welcome to NextStop - UM Campus Bus");
        System.out.println("=========================================");
        System.out.println("Loaded " + storage.getStopCount() + " stops, "
                + storage.getBusCount() + " buses, "
                + storage.getRequestCount() + " saved requests.");

        int choice = 0;
        while (choice != 6) {
            printMenu();
            choice = readInt("Your choice: ");
            try {
                if (choice == 1) {
                    viewStops();
                } else if (choice == 2) {
                    viewBuses();
                } else if (choice == 3) {
                    addTripRequest();
                } else if (choice == 4) {
                    viewStudentRequests();
                } else if (choice == 5) {
                    saveAndReport();
                } else if (choice == 6) {
                    saveAndExit();
                } else {
                    System.out.println("Please choose 1-6.");
                }
            } catch (InvalidStopSelectionException | BusFullException | DataFileException e) {
                System.out.println("Error: " + e.getMessage());
            } catch (Exception e) {
                System.out.println("Unexpected error: " + e.getMessage());
            }
        }
    }

    private void printMenu() {
        System.out.println();
        System.out.println("---------- MAIN MENU ----------");
        System.out.println("1. View all stops");
        System.out.println("2. View all buses");
        System.out.println("3. Make a trip request");
        System.out.println("4. View my trip requests");
        System.out.println("5. Save data + generate summary report");
        System.out.println("6. Save and exit");
    }

    private void viewStops() {
        BusStop[] stops = storage.getStops();
        System.out.println("\nID   | Stop name                                  | From prev | Waiting");
        for (int i = 0; i < storage.getStopCount(); i++) {
            System.out.printf("%-4s | %-42s | %5.1f km   | %d%n",
                    stops[i].getStopId(), stops[i].getStopName(),
                    stops[i].getDistanceFromPrevKm(), stops[i].getWaitingCount());
        }
    }

    private void viewBuses() {
        LoopBus[] buses = storage.getBuses();
        for (int i = 0; i < storage.getBusCount(); i++) {
            System.out.println("  " + buses[i].toString());
        }
    }

    private void addTripRequest() throws InvalidStopSelectionException, BusFullException, DataFileException {
        input.nextLine(); // clear leftover newline from the menu number
        System.out.print("Your matric number: ");
        String matric = input.nextLine().trim();
        System.out.print("Pickup stop id (e.g. S01): ");
        String pickup = input.nextLine().trim();
        System.out.print("Dropoff stop id (e.g. S09): ");
        String dropoff = input.nextLine().trim();

        TripRequest request = storage.addRequest(matric, pickup, dropoff);
        System.out.println("Request created: " + request.toString());
        // NOTE for Member 2: dispatch a bus to this request here.
    }

    private void viewStudentRequests() {
        input.nextLine(); // clear leftover newline from the menu number
        System.out.print("Your matric number: ");
        String matric = input.nextLine().trim();
        TripRequest[] results = new TripRequest[storage.getRequestCount()];
        int found = storage.getRequestsByStudent(matric, results);
        if (found == 0) {
            System.out.println("No requests found for " + matric);
        }
        for (int i = 0; i < found; i++) {
            System.out.println("  " + results[i].toString());
        }
    }

    private void saveAndReport() {
        try {
            fileManager.saveAll(storage);
            fileManager.generateSummaryReport(storage);
            System.out.println("Saved all files and generated summary_report.txt");
        } catch (Exception e) {
            System.out.println("Could not save: " + e.getMessage());
        }
    }

    private void saveAndExit() {
        try {
            fileManager.saveAll(storage);
            System.out.println("Data saved. Goodbye!");
        } catch (Exception e) {
            System.out.println("Could not save on exit: " + e.getMessage());
        }
    }

    /** Keeps asking until the user types a whole number. */
    private int readInt(String prompt) {
        System.out.print(prompt);
        while (!input.hasNextInt()) {
            System.out.print("Please enter a number. " + prompt);
            input.next(); // discard the bad token
        }
        return input.nextInt();
    }

    public static void main(String[] args) {
        new NextStopApp().run();
    }
}
