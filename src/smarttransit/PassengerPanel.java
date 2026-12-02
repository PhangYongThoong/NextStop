package smarttransit;

import java.awt.BorderLayout;
import java.awt.GridLayout;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

/** Booking form, ticket, live shuttles and AI chat. */
public class PassengerPanel extends DashboardPanel {
    private JComboBox<BusStop> pickupBox = new JComboBox<>();
    private JComboBox<BusStop> dropoffBox = new JComboBox<>();
    private JTextArea ticket = new JTextArea(9, 30);
    private DefaultTableModel shuttleModel = new DefaultTableModel(
            new String[] { "Bus", "At stop", "On board", "Reserved", "Free", "Status" }, 0) {
        @Override
        public boolean isCellEditable(int r, int c) { return false; }
    };
    private JTextArea chat = new JTextArea(8, 30);
    private JTextField question = new JTextField();
    private JButton askButton = Theme.button("Ask", Theme.GOLD);

    public PassengerPanel(AppFrame frame, TransitSystem system, AIFeatures ai, FileManager fm, CampusUser user) {
        super(frame, system, ai, fm, user);

        for (int i = 0; i < system.getStopCount(); i++) {
            pickupBox.addItem(system.getStop(i));
            dropoffBox.addItem(system.getStop(i));
        }
        if (system.getStopCount() > 1) dropoffBox.setSelectedIndex(1);

        // booking form
        JPanel book = Theme.card("Book a ride");
        JPanel form = new JPanel(new GridLayout(0, 1, 4, 4));
        form.setOpaque(false);
        form.add(Theme.label("Pickup"));
        form.add(pickupBox);
        form.add(Theme.label("Dropoff"));
        form.add(dropoffBox);
        JPanel buttons = new JPanel(new GridLayout(1, 2, 8, 0));
        buttons.setOpaque(false);
        JButton bookBtn = Theme.button("Book", Theme.NAVY);
        bookBtn.addActionListener(e -> doBook());
        JButton cancelBtn = Theme.button("Cancel booking", Theme.RED);
        cancelBtn.addActionListener(e -> doCancel());
        buttons.add(bookBtn);
        buttons.add(cancelBtn);
        form.add(buttons);
        JButton compareBtn = Theme.button("Compare two nearby stops", Theme.GOLD);
        compareBtn.addActionListener(e -> doCompare());
        form.add(compareBtn);
        book.add(form, BorderLayout.CENTER);

        JPanel ticketCard = Theme.card("My ticket");
        ticket.setEditable(false);
        ticket.setFont(Theme.MONO);
        ticket.setLineWrap(true);
        ticket.setWrapStyleWord(true);
        ticketCard.add(new JScrollPane(ticket), BorderLayout.CENTER);

        JPanel left = new JPanel(new BorderLayout(10, 10));
        left.setOpaque(false);
        left.add(book, BorderLayout.NORTH);
        left.add(ticketCard, BorderLayout.CENTER);

        JPanel live = Theme.card("Live shuttles");
        JTable table = new JTable(shuttleModel);
        table.setRowHeight(24);
        live.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel chatCard = Theme.card("AI Commuter Assistant");
        chat.setEditable(false);
        chat.setLineWrap(true);
        chat.setWrapStyleWord(true);
        chat.setFont(Theme.FONT);
        chat.setText("Ask me things like \"How do I get to FSKTM from the Main Gate?\"\n");
        chatCard.add(new JScrollPane(chat), BorderLayout.CENTER);
        JPanel askRow = new JPanel(new BorderLayout(6, 0));
        askRow.setOpaque(false);
        askRow.add(question, BorderLayout.CENTER);
        askRow.add(askButton, BorderLayout.EAST);
        askButton.addActionListener(e -> doAsk());
        question.addActionListener(e -> doAsk());
        chatCard.add(askRow, BorderLayout.SOUTH);

        JPanel right = new JPanel(new GridLayout(2, 1, 10, 10));
        right.setOpaque(false);
        right.add(live);
        right.add(chatCard);

        body.add(left, BorderLayout.WEST);
        body.add(right, BorderLayout.CENTER);
    }

    /** Compare Nearby Stops: walking time to two stops, destination = the selected drop-off. */
    private void doCompare() {
        JComboBox<BusStop> a = new JComboBox<>();
        JComboBox<BusStop> b = new JComboBox<>();
        for (int i = 0; i < system.getStopCount(); i++) {
            a.addItem(system.getStop(i));
            b.addItem(system.getStop(i));
        }
        a.setSelectedItem(pickupBox.getSelectedItem());
        if (system.getStopCount() > 2) b.setSelectedIndex(a.getSelectedIndex() == 0 ? 2 : 0);
        javax.swing.JTextField walkA = new javax.swing.JTextField("3");
        javax.swing.JTextField walkB = new javax.swing.JTextField("3");
        BusStop dest = (BusStop) dropoffBox.getSelectedItem();
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 6));
        p.add(Theme.label("Stop A"));
        p.add(a);
        p.add(Theme.label("Minutes to walk to A"));
        p.add(walkA);
        p.add(Theme.label("Stop B"));
        p.add(b);
        p.add(Theme.label("Minutes to walk to B"));
        p.add(walkB);
        p.add(Theme.label("Destination"));
        p.add(Theme.label(dest.getName()));
        int ok = javax.swing.JOptionPane.showConfirmDialog(this, p, "Compare nearby stops", javax.swing.JOptionPane.OK_CANCEL_OPTION);
        if (ok != javax.swing.JOptionPane.OK_OPTION) return;
        try {
            StopOption[] r = system.compareStops(((BusStop) a.getSelectedItem()).getStopId(), walkA.getText(),
                    ((BusStop) b.getSelectedItem()).getStopId(), walkB.getText(), dest.getStopId());
            String text = describeOption(r[0], r[2]) + "\n" + describeOption(r[1], r[2]) + "\n\n";
            if (r[2] == null) {
                text += "No bus with a free seat right now. Try again in a few minutes.";
            } else {
                text += "Best: walk to " + system.stopName(r[2].getStopId()) + ". It is now your pickup.";
                for (int i = 0; i < pickupBox.getItemCount(); i++)
                    if (pickupBox.getItemAt(i).getStopId().equals(r[2].getStopId())) pickupBox.setSelectedIndex(i);
            }
            Theme.showInfo(this, "Compare nearby stops", text);
        } catch (InvalidStopSelectionException | InvalidInputException ex) {
            Theme.showError(this, ex);
        }
    }

    private String describeOption(StopOption o, StopOption best) {
        String name = system.stopName(o.getStopId());
        if (!o.hasBus()) return name + ": no bus with a free seat can be caught.";
        return name + (o == best ? " (BEST)" : "") + ": bus " + o.getPlate() + " (" + system.loopName(o.getLoopCode())
                + "), walk " + o.getWalkMinutes() + " min, wait " + o.getWaitAtStop() + " min, ride " + o.getRideMinutes()
                + " min. Arrive in about " + o.getArriveMinutes() + " min, " + o.getFreeSeats() + " free seats.";
    }

    private void doBook() {
        BusStop p = (BusStop) pickupBox.getSelectedItem();
        BusStop d = (BusStop) dropoffBox.getSelectedItem();
        try {
            Booking bk = system.bookRide(user.getUserId(), p == null ? "" : p.getStopId(), d == null ? "" : d.getStopId());
            String msg = "Booking " + bk.getBookingId() + " confirmed on bus " + bk.getBusPlate() + ".";
            if (!bk.getNote().isEmpty()) msg += "\n" + bk.getNote() + ", so you were moved to the next nearest bus.";
            Theme.showInfo(this, "Booked", msg);
        } catch (BusFullException | InvalidStopSelectionException | DuplicateBookingException | ServiceUnavailableException e) {
            Theme.showError(this, e);
        }
        refreshLive();
    }

    private void doCancel() {
        try {
            Booking bk = system.cancelBooking(user.getUserId());
            Theme.showInfo(this, "Cancelled", "Booking " + bk.getBookingId() + " cancelled.");
        } catch (InvalidInputException e) {
            Theme.showError(this, e);
        }
        refreshLive();
    }

    private void doAsk() {
        String q = question.getText().trim();
        if (q.isEmpty()) return;
        question.setText("");
        askButton.setEnabled(false);
        chat.append("\nYou: " + q + "\nAssistant: thinking...");
        // run the AI call in the background so the window does not freeze
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return ai.commuterAssistant(user.getUserId(), q);
            }

            @Override
            protected void done() {
                String reply;
                try {
                    reply = get();
                } catch (Exception e) {
                    reply = "Error: " + e.getMessage();
                }
                String text = chat.getText();
                chat.setText(text.substring(0, text.length() - "thinking...".length()) + reply + "\n");
                askButton.setEnabled(true);
            }
        }.execute();
    }

    @Override
    public void refreshLive() {
        shuttleModel.setRowCount(0);
        for (int i = 0; i < system.getBusCount(); i++) {
            LoopBus b = system.getBus(i);
            shuttleModel.addRow(new Object[] { b.getPlateNumber() + " (" + b.getRouteCode() + ")", system.stopName(b.getCurrentStopId()), b.getOnboard(),
                    b.getReserved(), b.getFreeSeats() + " / " + b.getCapacity(),
                    b.isActive() ? (b.isFull() ? "FULL" : "ACTIVE") : "OUT OF SERVICE" });
        }

        Booking bk = system.getLatestBooking(user.getUserId());
        if (bk == null) {
            ticket.setText("No bookings yet.\nChoose a pickup and dropoff, then press Book.");
            return;
        }
        Route r = system.tripPath(bk);
        LoopBus bus = system.findBus(bk.getBusPlate());
        String t = "Booking:  " + bk.getBookingId() + "\n"
                + "Status:   " + bk.getStatus() + "\n"
                + "Bus:      " + bk.getBusPlate() + (bus == null ? "" : " (bus " + system.loopName(bus.getRouteCode()) + ")") + "\n"
                + "From:     " + system.stopName(bk.getPickupStopId()) + "\n"
                + "To:       " + system.stopName(bk.getDropoffStopId()) + "\n";
        if (bk.isActive()) {
            int eta = system.liveEtaMinutes(bk);
            t += (Booking.CONFIRMED.equals(bk.getStatus()) ? "Bus arrives in: " : "Arrive in: ") + eta + " min\n";
        }
        if (r != null) t += "Route:    " + r.describe(system) + String.format(" (%.1f km)", r.getTotalKm()) + "\n";
        if (!bk.getNote().isEmpty()) t += "Note:     " + bk.getNote() + "\n";
        t += "Booked:   " + bk.getCreatedAt();
        String friday = system.fridayReminder();
        if (friday != null) t += "\n\n* " + friday;
        if (!t.equals(ticket.getText())) ticket.setText(t);
    }
}
