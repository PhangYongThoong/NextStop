package smarttransit;

import java.awt.BorderLayout;
import java.awt.Color;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Parent of the three dashboards. AppFrame's 2-second timer calls
 * refreshLive() without knowing which dashboard it holds (polymorphism).
 */
public abstract class DashboardPanel extends JPanel {
    protected TransitSystem system;
    protected AIFeatures ai;
    protected FileManager fileManager;
    protected CampusUser user;
    protected AppFrame frame;
    protected JPanel body = new JPanel(new BorderLayout(10, 10));

    public DashboardPanel(AppFrame frame, TransitSystem system, AIFeatures ai, FileManager fileManager, CampusUser user) {
        super(new BorderLayout());
        this.frame = frame;
        this.system = system;
        this.ai = ai;
        this.fileManager = fileManager;
        this.user = user;

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.NAVY);
        header.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        JLabel title = new JLabel(user.getDashboardTitle());
        title.setFont(Theme.TITLE);
        title.setForeground(Color.WHITE);
        JLabel who = new JLabel(user.getName() + " (" + user.getUserId() + ")   ");
        who.setFont(Theme.FONT);
        who.setForeground(Theme.GOLD);
        JButton logout = Theme.button("Log out", Theme.GOLD);
        logout.addActionListener(e -> frame.showLogin());
        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        right.add(who, BorderLayout.CENTER);
        right.add(logout, BorderLayout.EAST);
        header.add(title, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        body.setBackground(Theme.BACKGROUND);
        body.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        add(body, BorderLayout.CENTER);
    }

    /** Re-reads live data from TransitSystem. Called every 2 seconds. */
    public abstract void refreshLive();
}
