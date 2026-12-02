package smarttransit;

/**
 * A shuttle driver. Each driver is assigned to one bus by plate number.
 * Drivers also run the fleet (there is no separate admin account): any driver can add a bus,
 * switch demo mode and simulation, and see all bookings and the report, but a driver can only
 * take out of service or remove their OWN bus.
 */
public class DriverUser extends CampusUser {
    private String busPlate;

    public DriverUser(String userId, String name, String password, String busPlate) {
        super(userId, name, password);
        this.busPlate = busPlate;
    }

    public String getBusPlate() { return busPlate; }
    public void setBusPlate(String busPlate) { this.busPlate = busPlate; }

    @Override
    public String getRole() { return "DRIVER"; }

    @Override
    public String getDashboardTitle() { return "Driver HUD - Bus " + busPlate; }

    @Override
    public String[] getMenuOptions() {
        return new String[] {
            "View my stop queue",
            "Drive to next required stop",
            "Start / end my shift (my bus in or out of service)",
            "View fleet",
            "Add a bus",
            "Remove my bus",
            "View all bookings",
            "Generate and save route efficiency report",
            "Ask the AI Dispatch Advisor",
            "Turn demo mode on / off",
            "Turn shortcut advisories on / off"
        };
    }

    @Override
    public String toFileString() {
        return "DRIVER|" + userId + "|" + name + "|" + password + "|" + busPlate;
    }
}
