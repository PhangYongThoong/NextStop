package smarttransit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * Parent of all accounts. Every subclass overrides the four abstract methods,
 * so ConsoleMenu, the Swing GUI and the web server can treat any account as a
 * plain User and still get role-specific behaviour (polymorphism).
 */
public abstract class CampusUser {
    protected String userId;
    protected String name;
    protected String password; // stored as sha256$salt$hash (older plain-text passwords are upgraded at login)

    public CampusUser(String userId, String name, String password) {
        this.userId = userId;
        this.name = name;
        this.password = password;
    }

    public String getUserId() { return userId; }
    public String getName() { return name; }
    public String getPassword() { return password; }

    /** Checks a typed password against the stored salted SHA-256 hash (or an old plain-text password). */
    public boolean checkPassword(String attempt) {
        if (attempt == null) return false;
        if (isPasswordHashed()) {
            String[] p = password.split("\\$");
            return p.length == 3 && p[2].equals(sha256Hex(p[1] + ":" + attempt));
        }
        return password.equals(attempt);
    }

    public boolean isPasswordHashed() {
        return password.startsWith("sha256$");
    }

    /** Replaces the password with a new salted hash of the given plain text. */
    public void setPlainPassword(String plain) {
        password = hashPassword(plain);
    }

    /** "sha256$" + random salt + "$" + SHA-256(salt + ":" + password), all in hex. */
    public static String hashPassword(String plain) {
        byte[] salt = new byte[8];
        new SecureRandom().nextBytes(salt);
        String saltHex = toHex(salt);
        return "sha256$" + saltHex + "$" + sha256Hex(saltHex + ":" + plain);
    }

    /** SHA-256 of a string as 64 hex characters (JDK MessageDigest, no external library). */
    public static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) sb.append(String.format("%02x", bytes[i]));
        return sb.toString();
    }

    /** "PASSENGER", "DRIVER" or "ADMIN". */
    public abstract String getRole();

    /** Title shown at the top of this user's dashboard. */
    public abstract String getDashboardTitle();

    /** Text-menu options for this role (shown by ConsoleMenu). */
    public abstract String[] getMenuOptions();

    /** One line for users.txt: ROLE|id|name|password|extra */
    public abstract String toFileString();

    @Override
    public String toString() {
        return getRole() + " " + userId + " (" + name + ")";
    }
}
