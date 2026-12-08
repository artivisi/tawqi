package id.artivisi.tawqi.service;

/** Values from requests (names, emails, reasons) written to the application log. */
final class LogText {

    private LogText() {
    }

    /** Replaces CR and LF so a value cannot start a forged log line. */
    static String clean(Object value) {
        return String.valueOf(value).replaceAll("[\r\n]", "_");
    }
}
