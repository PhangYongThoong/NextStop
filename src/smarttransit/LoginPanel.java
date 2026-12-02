package smarttransit;

import java.awt.Color;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;

/** Login, passenger sign-up and "open another window". */
public class LoginPanel extends JPanel {
    private AppFrame frame;
    private TransitSystem system;
    private JTextField idField = new JTextField(16);
    private JPasswordField passwordField = new JPasswordField(16);

    public LoginPanel(AppFrame frame, TransitSystem system, AIFeatures ai, FileManager fileManager) {
        super(new GridBagLayout());
        this.frame = frame;
        this.system = system;
        setBackground(Theme.NAVY);

        JPanel card = new JPanel(new GridBagLayout());
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createEmptyBorder(28, 36, 28, 36));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(5, 0, 5, 0);

        JLabel title = new JLabel("NextStop");
        title.setFont(Theme.TITLE.deriveFont(26f));
        title.setForeground(Theme.NAVY);
        card.add(title, c);
        JLabel sub = new JLabel("Demand-responsive campus shuttle");
        sub.setForeground(Theme.MUTED);
        card.add(sub, c);
        card.add(Theme.label("User ID"), c);
        idField.setFont(Theme.FONT);
        card.add(idField, c);
        card.add(Theme.label("Password"), c);
        passwordField.setFont(Theme.FONT);
        card.add(passwordField, c);

        JButton login = Theme.button("Log in", Theme.NAVY);
        login.addActionListener(e -> doLogin());
        passwordField.addActionListener(e -> doLogin());
        card.add(login, c);

        JPanel row = new JPanel(new GridLayout(1, 2, 8, 0));
        row.setOpaque(false);
        JButton signUp = Theme.button("Sign up", Theme.GOLD);
        signUp.addActionListener(e -> doSignUp());
        JButton another = Theme.button("Open another window", Theme.GREY);
        another.addActionListener(e -> AppFrame.open(system, ai, fileManager));
        row.add(signUp);
        row.add(another);
        card.add(row, c);

        JLabel demo = new JLabel("<html><small>Demo: passenger P01 / pass123 &nbsp; driver D02 / drive123</small></html>");
        demo.setForeground(Theme.MUTED);
        card.add(demo, c);
        add(card);
    }

    private void doLogin() {
        try {
            CampusUser u = system.login(idField.getText(), new String(passwordField.getPassword()));
            frame.showDashboard(u);
        } catch (AuthenticationException e) {
            Theme.showError(this, e);
        }
    }

    private void doSignUp() {
        JTextField id = new JTextField();
        JTextField name = new JTextField();
        JPasswordField pw = new JPasswordField();
        JTextField matric = new JTextField();
        Object[] form = { "User ID", id, "Full name", name, "Password (4+ characters)", pw, "Matric / staff no.", matric };
        int ok = JOptionPane.showConfirmDialog(this, form, "Passenger sign-up", JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;
        try {
            StudentUser p = system.signUp(id.getText(), name.getText(), new String(pw.getPassword()), matric.getText());
            String code = system.createRecoveryCode(p);
            JTextField codeField = new JTextField(code);   // selectable so it can be copied
            codeField.setEditable(false);
            codeField.setFont(Theme.MONO.deriveFont(18f));
            Object[] msg = { "Account " + p.getUserId() + " created.", " ",
                    "Your recovery code (shown only once - save it to reset a forgotten password):", codeField };
            JOptionPane.showMessageDialog(this, msg, "Welcome", JOptionPane.INFORMATION_MESSAGE);
            frame.showDashboard(p);
        } catch (InvalidInputException e) {
            Theme.showError(this, e);
        }
    }
}
