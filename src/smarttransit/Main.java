package smarttransit;

import java.awt.GraphicsEnvironment;
import java.util.Scanner;

/**
 * Entry point. Loads the data files, then shows the Scanner start menu.
 *
 * Run from the project folder:  java -cp out smarttransit.Main
 * Start the web server directly: java -cp out smarttransit.Main web
 */
public class Main {
    public static void main(String[] args) {
        FileManager fileManager = new FileManager("data");
        TransitSystem system = new TransitSystem();
        fileManager.loadAll(system);
        system.setFileManager(fileManager);
        AIFeatures ai = new AIFeatures(system, fileManager);

        // "web" argument: start only the server (used by the run-server scripts)
        if (args.length > 0 && args[0].equalsIgnoreCase("web")) {
            startWeb(system, ai, fileManager);
            return;
        }

        Scanner in = new Scanner(System.in);
        while (true) {
            System.out.println();
            System.out.println("=====================================");
            System.out.println("  NextStop - Campus Shuttle");
            System.out.println("=====================================");
            System.out.println("1. Open GUI (Swing)");
            System.out.println("2. Use text menu");
            System.out.println("3. Start website (web server for phones and laptops)");
            System.out.println("4. Start website and open GUI");
            System.out.println("0. Exit");
            System.out.print("Choose: ");
            String choice = in.hasNextLine() ? in.nextLine().trim() : "0";

            if (choice.equals("1") || choice.equals("4")) {
                if (GraphicsEnvironment.isHeadless()) {
                    System.out.println("No screen available for the GUI.");
                    continue;
                }
                if (choice.equals("4")) startWeb(system, ai, fileManager);
                AppFrame.open(system, ai, fileManager);
                if (choice.equals("1")) System.out.println("GUI opened. Close all windows to exit.");
                return; // the Swing windows (and web server) keep the program running
            } else if (choice.equals("2")) {
                new ConsoleMenu(system, ai, fileManager, in).run();
            } else if (choice.equals("3")) {
                if (startWeb(system, ai, fileManager)) {
                    System.out.println("Press Ctrl+C (or the red stop button in NetBeans) to stop the server.");
                    return; // the server threads keep the program running
                }
            } else if (choice.equals("0")) {
                System.out.println("Goodbye!");
                System.exit(0);
            } else {
                System.out.println("Please choose 0-4.");
            }
        }
    }

    /** Starts the web server. Returns false (with an explanation) if it could not start. */
    private static boolean startWeb(TransitSystem system, AIFeatures ai, FileManager fileManager) {
        try {
            new WebServer(system, ai, fileManager).start();
            return true;
        } catch (Exception e) {
            System.out.println("Could not start the web server: " + e.getMessage());
            return false;
        }
    }
}
