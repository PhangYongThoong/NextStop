package smarttransit;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/** Shared colours, fonts, buttons, cards and error dialogs for the Swing GUI. */
public class Theme {
    public static final Color NAVY = new Color(11, 46, 89);
    public static final Color GOLD = new Color(245, 179, 1);
    public static final Color BACKGROUND = new Color(243, 245, 249);
    public static final Color CARD = Color.WHITE;
    public static final Color TEXT = new Color(30, 41, 59);
    public static final Color MUTED = new Color(100, 116, 139);
    public static final Color BORDER = new Color(221, 226, 234);
    public static final Color GREEN = new Color(22, 163, 74);
    public static final Color RED = new Color(220, 38, 38);
    public static final Color GREY = new Color(148, 163, 184);
    public static final Color AMBER = new Color(217, 119, 6);

    public static final Font FONT = new Font("SansSerif", Font.PLAIN, 14);
    public static final Font BOLD = new Font("SansSerif", Font.BOLD, 14);
    public static final Font TITLE = new Font("SansSerif", Font.BOLD, 20);
    public static final Font MONO = new Font("Monospaced", Font.PLAIN, 13);

    public static JButton button(String text, Color background) {
        JButton b = new JButton(text);
        b.setFont(BOLD);
        b.setBackground(background);
        b.setForeground(background == GOLD ? NAVY : Color.WHITE);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        return b;
    }

    public static JButton button(String text) {
        return button(text, NAVY);
    }

    /** A white card with a bold heading. Add content to the CENTER of the returned panel. */
    public static JPanel card(String heading) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(BORDER),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)));
        if (heading != null) {
            JLabel h = new JLabel(heading);
            h.setFont(BOLD);
            h.setForeground(NAVY);
            p.add(h, BorderLayout.NORTH);
        }
        return p;
    }

    public static JLabel label(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FONT);
        l.setForeground(TEXT);
        return l;
    }

    /** "BusFullException" -> "Bus Full" */
    public static String titleFor(Exception e) {
        return WebServer.titleFor(e.getClass().getSimpleName());
    }

    /** Shows an exception in a dialog titled from its class name, e.g. "Bus Full". */
    public static void showError(Component parent, Exception e) {
        JOptionPane.showMessageDialog(parent, e.getMessage(), titleFor(e), JOptionPane.ERROR_MESSAGE);
    }

    public static void showInfo(Component parent, String title, String message) {
        JOptionPane.showMessageDialog(parent, message, title, JOptionPane.INFORMATION_MESSAGE);
    }
}
