package id.artivisi.tawqi.service;

import java.nio.charset.StandardCharsets;

/** Values from requests (names, emails, reasons, headers) written to the application log. */
public final class LogText {

    private LogText() {
    }

    /**
     * Short SHA-256 fingerprint of a presented credential, for the log: tells an operator which
     * key a client means (the same fingerprint of the key they hold) without writing any of the key.
     */
    public static String fingerprint(String credential) {
        return Commands.sha256Hex(credential.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
    }

    /** Replaces control characters (CR and LF among them) so a value cannot start a forged log line. */
    public static String clean(Object value) {
        // CR and LF first, in the form SpotBugs recognises as a log sanitiser; then the other control characters.
        return String.valueOf(value).replaceAll("[\r\n]", "_").replaceAll("\\p{Cntrl}", "_");
    }
}
