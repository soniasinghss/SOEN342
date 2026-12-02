package clinic;
import clinic.controller.CalendarExportController;
import clinic.domain.*;
import clinic.integration.ICal4jGateway;
import clinic.ui.SampleData;
import clinic.persistence.Database;
import clinic.persistence.ClinicStore;
import clinic.controller.AppointmentController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class CalendarExportTest {
    @TempDir Path dir;
    @Test void professionalExportIsPrivateAndDateFiltered() throws Exception {
        Clinic clinic = SampleData.load();
        Appointment a = clinic.getAppointments().getAll().get(0);
        var controller = new CalendarExportController(clinic, new ICal4jGateway());
        Path file = dir.resolve("calendar.ics");
        var type = CalendarExportCriteria.FilterType.PROFESSIONAL;
        assertEquals(1, controller.exportAppointments(new CalendarExportCriteria(type,
                a.getSlot().getProfessional().getId(), a.getTime().date()), file));
        String text = Files.readString(file);
        assertTrue(text.contains("BEGIN:VEVENT"));
        assertFalse(text.contains(a.getPatient().getFullName()));
        assertFalse(text.contains(a.getPatient().getRamqNo()));
        assertEquals(0, controller.exportAppointments(new CalendarExportCriteria(type,
                a.getSlot().getProfessional().getId(), a.getTime().date().plusDays(1)), dir.resolve("empty.ics")));
        assertFalse(Files.exists(dir.resolve("empty.ics")));
    }
    @Test void patientFilterAndCancellation() throws Exception {
        Clinic clinic = SampleData.load();
        Appointment a = clinic.getAppointments().getAll().get(0);
        var events = new ArrayList<CalendarEvent>();
        var controller = new CalendarExportController(clinic, (e,p) -> events.addAll(e));
        var criteria = new CalendarExportCriteria(CalendarExportCriteria.FilterType.PATIENT,
                Integer.toString(a.getPatient().getId()), LocalDate.of(2026,11,1));
        assertEquals(1, controller.exportAppointments(criteria, dir.resolve("x.ics")));
        new AppointmentController(clinic).cancelAppointment(a.getId());
        assertEquals(0, controller.exportAppointments(criteria, dir.resolve("x.ics")));
    }
    @Test void referralSurvivesDatabaseRoundTrip() throws Exception {
        Clinic clinic = SampleData.load();
        var booking = new AppointmentController(clinic);
        booking.startBooking(Appointment.Channel.PHONE);
        booking.registerPatient("Test", "Patient", "555-0100", null, null);
        booking.recordReferral(new Referral("Specialist referral", "Dr. External", "Cardiology", null));
        var slot = clinic.getSchedule().getAllSlots().stream().filter(AvailabilitySlot::isOpen).findFirst().orElseThrow();
        booking.selectSlot(slot.getId(), "Consultation");
        booking.confirmBooking();
        try (var db = Database.inMemory()) {
            var store = new ClinicStore(db);
            store.save(clinic);
            var loaded = store.load();
            var controller = new CalendarExportController(loaded, (e,p) -> assertEquals(1,e.size()));
            assertEquals(1, controller.exportAppointments(new CalendarExportCriteria(
                    CalendarExportCriteria.FilterType.REFERRAL_TYPE, "specialist referral", LocalDate.of(2026,11,1)), dir.resolve("referral.ics")));
        }
    }
}
