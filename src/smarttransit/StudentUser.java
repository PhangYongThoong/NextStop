package smarttransit;

import java.security.SecureRandom;

/**
 * A UM student or staff member who books shuttle rides.
 * A passenger can have a recovery code to reset a forgotten password. The code is shown
 * once and only a salted SHA-256 hash of it is stored, the same way as the password.
 */
public class StudentUser extends CampusUser {
    private static final String CODE_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O or 1/I mix-ups

    private String matricNo;
    private String recoveryHash = "";   // sha256$salt$hash of the recovery code, or "" if none

    // wrong-code lock-out (kept in memory only)
    private int failedResets = 0;
    private long resetLockedUntil = 0;

    public StudentUser(String userId, String name, String password, String matricNo) {
        super(userId, name, password);
        this.matricNo = matricNo;
    }

    public String getMatricNo() { return matricNo; }

    public boolean hasRecoveryCode() { return !recoveryHash.isEmpty(); }
    public void setRecoveryHash(String hash) { recoveryHash = hash == null ? "" : hash.trim(); }

    /** Makes a new random code like "K7QM-2XPA-9RTD", stores only its hash, and returns the code to show once. */
    public String newRecoveryCode() {
        SecureRandom random = new SecureRandom();
        String code = "";
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) code += "-";
            code += CODE_LETTERS.charAt(random.nextInt(CODE_LETTERS.length()));
        }
        recoveryHash = hashPassword(normaliseCode(code));
        return code;
    }

    /** Checks a typed recovery code (spaces, dashes and lower case are ignored). */
    public boolean checkRecoveryCode(String typed) {
        if (!hasRecoveryCode() || typed == null) return false;
        String[] p = recoveryHash.split("\\$");
        return p.length == 3 && p[2].equals(sha256Hex(p[1] + ":" + normaliseCode(typed)));
    }

    /** "k7qm 2xpa-9rtd" -> "K7QM2XPA9RTD" */
    public static String normaliseCode(String code) {
        return code.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    public boolean isResetLocked() { return System.currentTimeMillis() < resetLockedUntil; }

    /** After 5 wrong codes in a row, password resets are blocked for 10 minutes. */
    public void recordFailedReset() {
        failedResets++;
        if (failedResets >= 5) {
            resetLockedUntil = System.currentTimeMillis() + 10 * 60 * 1000;
            failedResets = 0;
        }
    }

    public void clearFailedResets() { failedResets = 0; resetLockedUntil = 0; }

    @Override
    public String getRole() { return "PASSENGER"; }

    @Override
    public String getDashboardTitle() { return "Passenger - Book a UM Shuttle"; }

    @Override
    public String[] getMenuOptions() {
        return new String[] {
            "View stops and live shuttle load",
            "Book a ride",
            "View my booking",
            "Cancel my booking",
            "Ask the AI Commuter Assistant",
            "Compare two nearby stops",
            "I'm on a bus without a booking"
        };
    }

    /** PASSENGER|id|name|password|matric|recoveryHash (the last field is empty if there is no code) */
    @Override
    public String toFileString() {
        return "PASSENGER|" + userId + "|" + name + "|" + password + "|" + matricNo + "|" + recoveryHash;
    }
}
