package id.artivisi.tawqi.web;

import id.artivisi.tawqi.config.TawqiProperties;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Date and time formatting for pages: Indonesian, in the institution's time zone. Used as {@code @fmt}. */
@Component("fmt")
public class DisplayFormat {

    private static final Locale INDONESIAN = Locale.of("id", "ID");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", INDONESIAN);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMMM yyyy, HH.mm zzz", INDONESIAN);

    private final ZoneId zone;

    public DisplayFormat(TawqiProperties properties) {
        this.zone = properties.institution().timeZone();
    }

    public String date(LocalDate date) {
        return DATE.format(date);
    }

    public String date(Instant instant) {
        return DATE.format(instant.atZone(zone));
    }

    public String dateTime(Instant instant) {
        return DATE_TIME.format(instant.atZone(zone));
    }
}
