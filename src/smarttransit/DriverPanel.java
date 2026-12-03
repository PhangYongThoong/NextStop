package smarttransit;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.IOException;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * Driver dashboard. Drivers also run the fleet (there is no separate admin):
 *  - My bus: colour-coded stop queue, load bar, next-stop button, start / end shift, trip log
 *  - Fleet & bookings: all buses, add a bus, remove MY bus, demo mode and simulation, all bookings
 *  - Report & AI: route efficiency report and the AI Dispatch Advisor
 * The passenger count comes from the AI camera on the driver's phone (website), so it is only shown here.
 */
public class DriverPanel extends DashboardPanel {
    private String plate;
    private JLabel busInfo = Theme.label("");
    private JProgressBar loadBar = new JProgressBar(0, 100);
    private JButton shiftButton = Theme.button("End shift", Theme.AMBER);
    private DefaultTableModel queueModel = readOnlyModel(new String[] { "#", "Action", "Stop", "Pick up", "Drop off" });
    private DefaultTableModel fleetModel = readOnlyModel(new String[] { "ID", "Plate", "Route", "Status", "At stop",
            "On board (AI camera)", "Reserved", "Capacity", "Load" });
    private DefaultTableModel bookingModel = readOnlyModel(new String[] { "ID", "Passenger", "Pickup", "Dropoff", "Bus",
            "Status", "ETA", "Created", "Note" });
    private JTextArea log = new JTextArea(8, 30);
    private JTextField newPlate = new JTextField(8);
    private JTextField newCapacity = new JTextField("30", 4);
    private JComboBox<String> newRoute = new JComboBox<>();
    private JComboBox<String> newType = new JComboBox<>();
    private JCheckBox demoBox = new JCheckBox("Demo mode (allow bookings outside service hours)");
    private JCheckBox shortcutBox = new JCheckBox("Shortcut advisories (offer a shortcut that saves at least 1 km)");
    private JCheckBox simBox = new JCheckBox("Simulation (buses move by themselves, needs the web server)");
    private JTextArea report = new JTextArea();
    private JTextArea advisor = new JTextArea();
    private JLabel stats = Theme.label("");

    public DriverPanel(AppFrame frame, TransitSystem system, AIFeatures ai, FileManager fm, CampusUser user) {
        super(frame, system, ai, fm, user);
        plate = ((DriverUser) user).getBusPlate();
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(Theme.BOLD);
        tabs.addTab("My bus", buildMyBusTab());
        tabs.addTab("Fleet & bookings", buildFleetTab());
        tabs.addTab("Report & AI", buildReportTab());
        body.add(stats, BorderLayout.NORTH);
        body.add(tabs, BorderLayout.CENTER);
    }

    private static DefaultTableModel readOnlyModel(String[] columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    // ---------------- My bus ----------------
    private JPanel buildMyBusTab() {
        JPanel tab = new JPanel(new BorderLayout(10, 10));
        tab.setBackground(Theme.BACKGROUND);

        JPanel top = Theme.card("My bus");
        busInfo.setFont(Theme.BOLD);
        loadBar.setStringPainted(true);
        loadBar.setFont(Theme.BOLD);
        top.add(busInfo, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout(10, 0));
        south.setOpaque(false);
        south.add(loadBar, BorderLayout.CENTER);
        shiftButton.addActionListener(e -> {
            try {
                String status = system.toggleOwnService((DriverUser) user, plate);
                Theme.showInfo(this, "Shift", LoopBus.ACTIVE.equals(status) ? "Shift started: your bus is in service."
                        : "Shift ended: your bus is out of service.");
            } catch (InvalidInputException ex) {
                Theme.showError(this, ex);
            }
            refreshLive();
        });
        south.add(shiftButton, BorderLayout.EAST);
        top.add(south, BorderLayout.SOUTH);

        JPanel queueCard = Theme.card("Stop queue (green = STOP, grey = SKIP, red = SKIP: FULL)");
        JTable table = new JTable(queueModel);
        table.setRowHeight(28);
        table.setFont(Theme.FONT);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                String action = String.valueOf(queueModel.getValueAt(row, 1));
                if (action.equals("STOP")) c.setBackground(new Color(220, 252, 231));
                else if (action.startsWith("SKIP:")) c.setBackground(new Color(254, 226, 226));
                else c.setBackground(new Color(241, 245, 249));
                c.setForeground(action.equals("SKIP") ? Theme.MUTED : Theme.TEXT);
                return c;
            }
        });
        queueCard.add(new JScrollPane(table), BorderLayout.CENTER);
        JButton next = Theme.button("Drive to next required stop", Theme.GREEN);
        next.setFont(Theme.TITLE);
        next.addActionListener(e -> {
            try {
                /*Route[] offer = system.shortcutOffer(system.findBus(plate));   // shortcut advisory
                if (offer != null) {
                    int answer = javax.swing.JOptionPane.showConfirmDialog(this, String.format(
                            "Shortcut available: %.1f km by the shortest road instead of %.1f km on the route.%n"
                            + "Nobody is waiting or getting off at the %d stop(s) it misses.%n%nTake the shortcut?",
                            offer[1].getTotalKm(), offer[0].getTotalKm(), offer[0].getStopsPassed()),
                            "Shortcut advisory", javax.swing.JOptionPane.YES_NO_OPTION);
                    system.answerShortcut((DriverUser) user, answer == javax.swing.JOptionPane.YES_OPTION);
                }*/

                // Try to wire map popup into driver shortcut advisory
                // Shortcut advisory: Google-Maps-style popup (Member 2) when a shortcut saves km.
                if (system.shortcutOffer(system.findBus(plate)) != null) {
                    //boolean taken = ShortcutMapBridge.show(this, system.findBus(plate), system);
                    boolean taken = ShortcutMapBridge.show(frame, system.findBus(plate), system);
                    system.answerShortcut((DriverUser) user, taken);
                }

                
                Theme.showInfo(this, "Next stop", system.driveToNextStop(plate));
            } catch (InvalidInputException ex) {
                Theme.showError(this, ex);
            }
            refreshLive();
        });
        queueCard.add(next, BorderLayout.SOUTH);

        JPanel logCard = Theme.card("Trip log");
        log.setEditable(false);
        log.setFont(Theme.MONO);
        logCard.add(new JScrollPane(log), BorderLayout.CENTER);

        tab.add(top, BorderLayout.NORTH);
        tab.add(queueCard, BorderLayout.CENTER);
        tab.add(logCard, BorderLayout.EAST);
        return tab;
    }

    // ---------------- Fleet & bookings ----------------
    private JPanel buildFleetTab() {
        JPanel tab = new JPanel(new GridLayout(2, 1, 10, 10));
        tab.setBackground(Theme.BACKGROUND);

        JPanel fleetCard = Theme.card("Fleet (on board = latest AI camera count from each driver's phone)");
        JTable fleetTable = new JTable(fleetModel);
        fleetTable.setRowHeight(24);
        fleetCard.add(new JScrollPane(fleetTable), BorderLayout.CENTER);

        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        tools.setOpaque(false);
        for (int i = 0; i < system.getRouteCount(); i++) newRoute.addItem(system.getShuttleRoute(i).getCode());
        tools.add(Theme.label("New bus plate"));
        tools.add(newPlate);
        tools.add(Theme.label("Capacity"));
        tools.add(newCapacity);
        tools.add(Theme.label("Route"));
        tools.add(newRoute);
        newType.addItem(StandardLoopBus.TYPE);
        newType.addItem(ExpressLoopBus.TYPE);
        tools.add(Theme.label("Type"));
        tools.add(newType);
        JButton add = Theme.button("Add bus", Theme.GREEN);
        add.addActionListener(e -> {
            try {
                LoopBus b = system.addBusForDriver((DriverUser) user, newPlate.getText(), newCapacity.getText(), (String) newRoute.getSelectedItem(),
                        (String) newType.getSelectedItem());
                plate = ((DriverUser) user).getBusPlate();
                Theme.showInfo(this, "Bus added", "Added " + b.getPlateNumber() + " as " + b.getBusId()
                        + (plate.equals(b.getPlateNumber()) ? ". It is now your bus." : "."));
                newPlate.setText("");
            } catch (InvalidInputException ex) {
                Theme.showError(this, ex);
            }
            refreshLive();
        });
        tools.add(add);
        JButton remove = Theme.button("Remove my bus", Theme.RED);
        remove.addActionListener(e -> {
            try {
                system.removeOwnBus((DriverUser) user, plate);
                Theme.showInfo(this, "Bus removed", "Your bus " + plate + " was removed. Add a bus to drive again.");
            } catch (InvalidInputException ex) {
                Theme.showError(this, ex);
            }
            refreshLive();
        });
        tools.add(remove);
        demoBox.setOpaque(false);
        simBox.setOpaque(false);
        shortcutBox.setOpaque(false);
        shortcutBox.addActionListener(e -> system.setShortcutMode(shortcutBox.isSelected()));
        demoBox.addActionListener(e -> system.setDemoMode(demoBox.isSelected()));
        simBox.addActionListener(e -> system.setSimulationMode(simBox.isSelected()));
        tools.add(demoBox);
        tools.add(simBox);
        tools.add(shortcutBox);
        fleetCard.add(tools, BorderLayout.SOUTH);

        JPanel bookingsCard = Theme.card("All bookings (newest first)");
        JTable bookingTable = new JTable(bookingModel);
        bookingTable.setRowHeight(24);
        bookingsCard.add(new JScrollPane(bookingTable), BorderLayout.CENTER);

        tab.add(fleetCard);
        tab.add(bookingsCard);
        return tab;
    }

    // ---------------- Report & AI ----------------
    private JPanel buildReportTab() {
        JPanel tab = new JPanel(new GridLayout(1, 2, 10, 10));
        tab.setBackground(Theme.BACKGROUND);
        JPanel reportCard = Theme.card("Route efficiency report");
        report.setEditable(false);
        report.setFont(Theme.MONO);
        reportCard.add(new JScrollPane(report), BorderLayout.CENTER);
        JButton gen = Theme.button("Generate and save report", Theme.NAVY);
        gen.addActionListener(e -> {
            String text = system.buildReport();
            report.setText(text);
            try {
                Theme.showInfo(this, "Report saved", "Saved to " + fileManager.writeReport(text));
            } catch (IOException ex) {
                Theme.showInfo(this, "Report not saved", ex.getMessage());
            }
        });
        reportCard.add(gen, BorderLayout.SOUTH);

        JPanel aiCard = Theme.card("AI Dispatch Advisor");
        advisor.setEditable(false);
        advisor.setLineWrap(true);
        advisor.setWrapStyleWord(true);
        advisor.setFont(Theme.FONT);
        aiCard.add(new JScrollPane(advisor), BorderLayout.CENTER);
        JButton ask = Theme.button("Ask for three dispatch actions", Theme.GOLD);
        ask.addActionListener(e -> {
            ask.setEnabled(false);
            advisor.setText("Thinking...");
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() {
                    return ai.dispatchAdvisor(user.getUserId());
                }

                @Override
                protected void done() {
                    try {
                        advisor.setText(get());
                    } catch (Exception ex) {
                        advisor.setText("Error: " + ex.getMessage());
                    }
                    ask.setEnabled(true);
                }
            }.execute();
        });
        aiCard.add(ask, BorderLayout.SOUTH);
        tab.add(reportCard);
        tab.add(aiCard);
        report.setText(system.buildReport());
        return tab;
    }

    @Override
    public void refreshLive() {
        plate = ((DriverUser) user).getBusPlate();
        LoopBus b = system.findBus(plate);
        if (b == null) {
            busInfo.setText("Bus " + plate + " is not in the fleet. Add a bus in the Fleet tab to drive again.");
            queueModel.setRowCount(0);
            shiftButton.setEnabled(false);
        } else {
            busInfo.setText("Bus " + plate + " (route " + b.getRouteCode() + ")  |  At: " + system.stopName(b.getCurrentStopId())
                    + "  |  On board " + b.getOnboard() + " (AI camera), reserved " + b.getReserved() + ", capacity "
                    + b.getCapacity() + "  |  " + b.getStatus().replace("_", " ") + (b.isGpsLive() ? "  |  GPS live" : ""));
            loadBar.setValue(b.getLoadPercent());
            loadBar.setString(b.getLoadPercent() + "% full");
            loadBar.setForeground(b.getLoadPercent() >= 90 ? Theme.RED : b.getLoadPercent() >= 70 ? Theme.AMBER : Theme.GREEN);
            shiftButton.setEnabled(true);
            shiftButton.setText(b.isActive() ? "End shift" : "Start shift");

            String[][] q = system.getDriverQueue(plate);
            queueModel.setRowCount(0);
            for (int i = 0; i < q.length; i++) {
                queueModel.addRow(new Object[] { i + 1, q[i][2].replace("_", ": "), q[i][1], q[i][3], q[i][4] });
            }
            if (q.length == 0) queueModel.addRow(new Object[] { "", "-", "No required stops - wait for bookings", "", "" });
        }

        String[] lines = system.getTripLog(plate, 30);
        String text = "";
        for (int i = 0; i < lines.length; i++) text += lines[i] + "\n";
        if (!text.equals(log.getText())) log.setText(text);

        fleetModel.setRowCount(0);
        for (int i = 0; i < system.getBusCount(); i++) {
            LoopBus x = system.getBus(i);
            fleetModel.addRow(new Object[] { x.getBusId(), x.getPlateNumber() + (x.getPlateNumber().equals(plate) ? " (mine)" : ""),
                    x.getRouteCode(), x.getStatus(), system.stopName(x.getCurrentStopId()), x.getOnboard(), x.getReserved(),
                    x.getCapacity(), x.getLoadPercent() + "%" + (x.isFull() ? " FULL" : "") });
        }
        bookingModel.setRowCount(0);
        for (int i = system.getBookingCount() - 1; i >= 0; i--) {
            Booking bk = system.getBooking(i);
            bookingModel.addRow(new Object[] { bk.getBookingId(), bk.getPassengerId(), system.stopName(bk.getPickupStopId()),
                    system.stopName(bk.getDropoffStopId()), bk.getBusPlate(), bk.getStatus(), bk.getEtaMinutes() + " min",
                    bk.getCreatedAt(), bk.getNote() });
        }
        if (demoBox.isSelected() != system.isDemoMode()) demoBox.setSelected(system.isDemoMode());
        if (simBox.isSelected() != system.isSimulationMode()) simBox.setSelected(system.isSimulationMode());
        if (shortcutBox.isSelected() != system.isShortcutMode()) shortcutBox.setSelected(system.isShortcutMode());
        stats.setText("Confirmed " + system.countBookings(Booking.CONFIRMED) + "   Boarded "
                + system.countBookings(Booking.BOARDED) + "   Completed " + system.getTripsCompleted()
                + "   Stops skipped " + system.getStopsSkipped()
                + String.format("   Shortcut km saved %.1f   Fuel saved %.2f L", system.getKmSaved(), system.getFuelSaved())
                + (system.getAverageWait() < 0 ? "" : String.format("   Avg wait %.1f min (fixed timetable %.0f)",
                        system.getAverageWait(), TransitSystem.FIXED_SCHEDULE_WAIT)));
    }
}
