package smarttransit;

import java.awt.Dimension;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/** Main window. Switches between the login screen and the dashboard for the user's role. */
public class AppFrame extends JFrame {
    private TransitSystem system;
    private AIFeatures ai;
    private FileManager fileManager;
    private DashboardPanel dash;
    private Timer timer;

    public AppFrame(TransitSystem system, AIFeatures ai, FileManager fileManager) {
        super("NextStop");
        this.system = system;
        this.ai = ai;
        this.fileManager = fileManager;
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(1000, 680));
        setLocationByPlatform(true);

        // live refresh every 2 seconds
        timer = new Timer(2000, e -> {
            if (dash != null) dash.refreshLive();
        });
        timer.start();
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                timer.stop();
            }
        });
        showLogin();
    }

    /** Opens a new window (several windows can share one TransitSystem). */
    public static void open(TransitSystem system, AIFeatures ai, FileManager fileManager) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (Exception ignored) {
                // keep default look
            }
            new AppFrame(system, ai, fileManager).setVisible(true);
        });
    }

    public void showLogin() {
        dash = null;
        setTitle("NextStop - Login");
        setContentPane(new LoginPanel(this, system, ai, fileManager));
        revalidate();
        repaint();
    }

    public void showDashboard(CampusUser user) {
        if (user instanceof StudentUser) dash = new PassengerPanel(this, system, ai, fileManager, user);
        else dash = new DriverPanel(this, system, ai, fileManager, user);
        setTitle("NextStop - " + user.getDashboardTitle());
        setContentPane(dash);
        dash.refreshLive();
        revalidate();
        repaint();
    }
}
