package smarttransit;

/**
 * Entry point. Loads the data files and starts the NextStop website (the program's GUI:
 * HTML/CSS/JavaScript served by WebServer; all processing is done in Java).
 *
 * Run from the project folder:  java -cp out smarttransit.Main
 * (the old "web" argument still works and does the same)
 */
public class Main {
    public static void main(String[] args) {
        FileManager fileManager = new FileManager("data");
        TransitSystem system = new TransitSystem();
        fileManager.loadAll(system);
        system.setFileManager(fileManager);
        AIFeatures ai = new AIFeatures(system, fileManager);
        try {
            new WebServer(system, ai, fileManager).start();
        } catch (Exception e) {
            System.out.println("Could not start the web server: " + e.getMessage());
            System.exit(1);
        }
        System.out.println("Open one of the addresses above in a browser.");
        System.out.println("Press Ctrl+C (or the red stop button in NetBeans) to stop the server.");
        // the server threads keep the program running
    }
}
