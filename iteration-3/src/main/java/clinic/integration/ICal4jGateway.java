package clinic.integration;
import clinic.domain.CalendarEvent;
import clinic.domain.CalendarGateway;
import net.fortuna.ical4j.data.CalendarOutputter;
import net.fortuna.ical4j.model.Calendar;
import net.fortuna.ical4j.model.DateTime;
import net.fortuna.ical4j.model.component.VEvent;
import net.fortuna.ical4j.model.property.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class ICal4jGateway implements CalendarGateway {
    private static final ZoneId ZONE = ZoneId.of("America/Toronto");
    public void export(List<CalendarEvent> events, Path destination) throws IOException {
        if (!destination.toString().toLowerCase(Locale.ROOT).endsWith(".ics"))
            throw new IllegalArgumentException("Use an .ics filename");
        Calendar calendar = new Calendar();
        calendar.getProperties().add(new ProdId("-//SOEN342//Clinic Calendar//EN"));
        calendar.getProperties().add(Version.VERSION_2_0);
        calendar.getProperties().add(CalScale.GREGORIAN);
        for (CalendarEvent event : events) {
            VEvent item = new VEvent(utc(event.start()), utc(event.end()), "Clinic Appointment");
            item.getProperties().add(new Uid(event.uid()));
            calendar.getComponents().add(item);
        }
        Path target = destination.toAbsolutePath();
        Path temp = Files.createTempFile(target.getParent(), "calendar-", ".tmp");
        try {
            try (var stream = Files.newOutputStream(temp)) {
                new CalendarOutputter().output(calendar, stream);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            throw new IOException("Calendar export failed", e);
        } finally { Files.deleteIfExists(temp); }
    }
    private DateTime utc(LocalDateTime time) {
        DateTime result = new DateTime(Date.from(time.atZone(ZONE).toInstant()));
        result.setUtc(true);
        return result;
    }
}
