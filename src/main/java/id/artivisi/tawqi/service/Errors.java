package id.artivisi.tawqi.service;

import java.util.ArrayList;
import java.util.List;

/** Error text for delivery records shown to admins. */
public final class Errors {

    private Errors() {
    }

    /**
     * The exception and its causes, outermost first, e.g.
     * {@code ConnectException ← UnresolvedAddressException} or
     * {@code MailSendException: Mail server connection failed ← ConnectException: Connection refused}.
     * A null message is left out instead of printed as "null", and so is a wrapper of the same
     * class without a message of its own.
     */
    public static String describe(Throwable e) {
        List<String> parts = new ArrayList<>();
        String previous = null;
        for (Throwable t = e; t != null && parts.size() < 5; t = t.getCause() == t ? null : t.getCause()) {
            String name = t.getClass().getSimpleName();
            String message = t.getMessage();
            boolean silent = message == null || message.isBlank();
            if (!(silent && name.equals(previous))) {
                parts.add(name + (silent ? "" : ": " + message));
            }
            previous = name;
        }
        return String.join(" ← ", parts);
    }
}
