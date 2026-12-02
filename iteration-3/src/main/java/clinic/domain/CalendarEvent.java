package clinic.domain;
import java.time.LocalDateTime;

/** Only the fields approved for external export. */
public record CalendarEvent(String uid, LocalDateTime start, LocalDateTime end) {}
