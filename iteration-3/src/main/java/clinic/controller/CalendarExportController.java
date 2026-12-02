package clinic.controller;
import clinic.domain.*;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

public final class CalendarExportController {
    private final Clinic clinic;
    private final CalendarGateway gateway;
    public CalendarExportController(Clinic clinic, CalendarGateway gateway) {
        this.clinic = clinic;
        this.gateway = gateway;
    }
    public int exportAppointments(CalendarExportCriteria criteria, Path destination) throws IOException {
        List<CalendarEvent> events = clinic.getAppointments().getAll().stream()
                .filter(Appointment::isBooked)
                .filter(a -> !a.getTime().date().isBefore(criteria.startDate()))
                .filter(a -> matches(a, criteria))
                .map(this::toEvent)
                .sorted(Comparator.comparing(CalendarEvent::start)).toList();
        if (!events.isEmpty()) gateway.export(events, destination);
        return events.size();
    }
    private boolean matches(Appointment a, CalendarExportCriteria c) {
        return switch (c.type()) {
            case PROFESSIONAL -> a.getSlot().getProfessional().getId().equalsIgnoreCase(c.value());
            case PATIENT -> Integer.toString(a.getPatient().getId()).equals(c.value());
            case REFERRAL_TYPE -> a.getReferral() != null && a.getReferral().type().equalsIgnoreCase(c.value());
        };
    }
    private CalendarEvent toEvent(Appointment a) {
        TimeSlot t = a.getTime();
        return new CalendarEvent("appointment-" + a.getId() + "@soen342-clinic",
                LocalDateTime.of(t.date(), t.start()), LocalDateTime.of(t.date(), t.end()));
    }
}
