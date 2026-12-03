package nextstop;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.FlowLayout;
import java.awt.RenderingHints;

/**
 * Member 2 - ShortcutAdvisoryDialog.java
 *
 * A popup dialog that lets the DRIVER SEE the suggested shortcut route before
 * deciding. When NextStopEngine.getShortcutAdvisory(...) returns a non-empty
 * advisory, Member 4's GUI calls:
 *
 *     boolean taken = ShortcutAdvisoryDialog.show(parentFrame, bus, engine, stops, stopCount);
 *
 * The dialog draws a schematic of the upcoming stops (a straight "route line"
 * with one node per stop): SKIP stops are grey, the first stop that needs
 * service is highlighted green and marked as the shortcut target, and the
 * advisory text (how many stops are skipped, minutes saved) is shown above.
 * The driver answers YES (take the shortcut) or NO (stay on route).
 *
 * Pure Java Swing + arrays only - no Collections. If the advisory is empty,
 * show() simply returns false without popping anything up.
 */
public class ShortcutAdvisoryDialog extends JDialog {

    private boolean taken = false;

    /**
     * Builds (but does not yet display) the dialog. Use show(...) instead.
     */
    private ShortcutAdvisoryDialog(JFrame parent, String advisory, String[] nodeLabels,
                                   int skipCount, String targetStopName) {
        super(parent, "NextStop - Shortcut Advisory", true); // modal

        JPanel top = new JPanel(new BorderLayout(10, 10));
        top.setBackground(new Color(250, 250, 245));
        JLabel title = new JLabel("  Suggested shortcut route");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 15f));
        top.add(title, BorderLayout.NORTH);
        JLabel text = new JLabel("  " + advisory);
        top.add(text, BorderLayout.CENTER);

        // The schematic: one node per upcoming stop along a horizontal line.
        RouteCanvas canvas = new RouteCanvas(nodeLabels, skipCount, targetStopName);
        canvas.setPreferredSize(new Dimension(720, 150));
        canvas.setBackground(new Color(250, 250, 245));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 20, 8));
        JButton yes = new JButton("Take shortcut");
        JButton no = new JButton("Stay on route");
        yes.addActionListener(e -> { taken = true; dispose(); });
        no.addActionListener(e -> { taken = false; dispose(); });
        buttons.add(yes);
        buttons.add(no);

        setLayout(new BorderLayout());
        add(top, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(parent); // center over the main window
    }

    /** Draws the upcoming stops as nodes on a route line. */
    private static class RouteCanvas extends JComponent {
        private final String[] nodeLabels;
        private final int skipCount;
        private final String targetStopName;

        RouteCanvas(String[] nodeLabels, int skipCount, String targetStopName) {
            this.nodeLabels = nodeLabels;
            this.skipCount = skipCount;
            this.targetStopName = targetStopName;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int n = nodeLabels.length;
            int width = getWidth();
            int midY = getHeight() / 2 - 10;
            int margin = 60;
            int step = n > 1 ? (width - 2 * margin) / (n - 1) : 0;

            // Route line, then the green "shortcut arc" over the skipped stops.
            g2.setStroke(new BasicStroke(2f));
            g2.setColor(new Color(180, 180, 180));
            g2.drawLine(margin, midY, width - margin, midY);
            if (skipCount > 0) {
                g2.setColor(new Color(0, 150, 90));
                g2.setStroke(new BasicStroke(3f));
                int arcWidth = step * skipCount;
                g2.drawArc(margin, midY - 28, arcWidth, 56, 0, 180);
            }

            // One node per upcoming stop.
            g2.setFont(g2.getFont().deriveFont(10f));
            for (int i = 0; i < n; i++) {
                int x = margin + i * step;
                boolean skipped = i < skipCount;
                boolean target = i == skipCount;
                if (skipped) {
                    g2.setColor(new Color(160, 160, 160));
                } else if (target) {
                    g2.setColor(new Color(0, 150, 90));
                } else {
                    g2.setColor(new Color(60, 90, 200));
                }
                g2.fillOval(x - 6, midY - 6, 12, 12);
                String label = nodeLabels[i] + (target ? " (GO HERE)" : "");
                int strW = g2.getFontMetrics().stringWidth(label);
                g2.drawString(label, x - strW / 2, midY + 22);
            }
            g2.setColor(new Color(90, 90, 90));
            g2.drawString("Grey = skipped (empty)   Green = shortcut target: " + targetStopName,
                          margin, midY + 45);
        }
    }

    /**
     * Shows the advisory popup when there is something to skip.
     *
     * @return true when the driver chose "Take shortcut", false otherwise
     *         (including when the advisory is empty and no popup appeared).
     */
    public static boolean show(JFrame parent, LoopBus bus, NextStopEngine engine,
                               BusStop[] stops, int stopCount) {
        String advisory = engine.getShortcutAdvisory(bus, stops, stopCount);
        if (advisory.isEmpty()) {
            return false; // nothing to shortcut: no popup
        }

        // Re-walk the upcoming stops to build the schematic nodes (plain arrays).
        int idx = engine.indexOfStop(bus.getCurrentStopId(), stops, stopCount);
        if (idx < 0) {
            return false;
        }
        boolean counter = LoopBus.DIR_COUNTER.equals(bus.getDirection());
        String[] nodeLabels = new String[stopCount];
        int skipped = 0;
        String targetName = "";
        for (int step = 0; step < stopCount; step++) {
            idx = counter ? (idx - 1 + stopCount) % stopCount : (idx + 1) % stopCount;
            BusStop st = stops[idx];
            boolean empty = st.getWaitingCount() == 0 && st.getAlightingCount() == 0;
            if (!empty) {
                nodeLabels[skipped] = st.getStopName();
                targetName = st.getStopName();
                break;
            }
            nodeLabels[skipped] = st.getStopName();
            skipped++;
        }
        // Trim the node array to just what we show (skipped stops + target).
        String[] shown = new String[skipped + 1];
        for (int i = 0; i <= skipped; i++) {
            shown[i] = nodeLabels[i];
        }
        if (skipped == 0) {
            return false; // first stop already needs service
        }

        ShortcutAdvisoryDialog dlg =
            new ShortcutAdvisoryDialog(parent, advisory, shown, skipped, targetName);
        dlg.setVisible(true); // modal: blocks until the driver answers
        return dlg.taken;
    }
}
