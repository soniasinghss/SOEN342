package clinic;

import clinic.controller.AppointmentController;
import clinic.controller.AvailabilitySearchController;
import clinic.domain.Appointment;
import clinic.domain.AvailabilitySlot;
import clinic.domain.Clinic;
import clinic.domain.Patient;
import clinic.domain.SearchCriteria;
import clinic.persistence.ClinicStore;
import clinic.persistence.DataAccessException;
import clinic.persistence.Database;
import clinic.ui.SampleData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistenceTest {

    private static final LocalDate NOV2 = LocalDate.of(2026, 11, 2);
    private static final SearchCriteria CARDIO_ECG =
            SearchCriteria.any().withSpecialty("Cardiology").between(NOV2, NOV2).forService("ECG");

    private Path file;

    @BeforeEach
    void setUp() throws IOException {
        file = Files.createTempFile("clinic-test", ".db");
        Files.delete(file); // let SQLite create it
    }

    @AfterEach
    void tearDown() throws IOException {
        Files.deleteIfExists(file);
    }

    /** Opens the file, loads the clinic, lets the test change it, saves, and closes: one "app run". */
    private Clinic run(java.util.function.Consumer<Clinic> session) {
        try (Database db = Database.open(file.toString())) {
            ClinicStore store = new ClinicStore(db);
            Clinic clinic = store.load();
            if (clinic.isEmpty()) {
                clinic = SampleData.load();
            }
            session.accept(clinic);
            store.save(clinic);
            return clinic;
        }
    }

    private Clinic reload() {
        try (Database db = Database.open(file.toString())) {
            return new ClinicStore(db).load();
        }
    }

    private static AvailabilitySlot slot(Clinic clinic, String professional, String date, String start) {
        return clinic.getSchedule().getAllSlots().stream()
                .filter(s -> s.getProfessional().hasName(professional)
                        && s.getTime().date().toString().equals(date)
                        && s.getTime().start().toString().equals(start))
                .findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ basics

    @Test
    void newDatabaseLoadsAnEmptyClinic() {
        try (Database db = Database.inMemory()) {
            assertTrue(new ClinicStore(db).load().isEmpty());
        }
    }

    @Test
    void sampleDataRoundTrip() {
        run(c -> { });
        Clinic c = reload();
        assertEquals(6, c.getProfessionals().size());
        assertEquals(13, c.getSchedule().getAllSlots().size());
        assertEquals(9, c.getPatients().getAll().size());
        assertEquals(5, c.getResources().getResources().size());
        assertEquals(4, c.getServices().size());
        assertEquals(2, c.findService("ECG").getRequirements().size());
        assertEquals(4, c.getAppointments().getAll().size());

        Patient fatima = c.getPatients().find("438-555-0103").orElseThrow();
        assertNull(fatima.getRamqNo(), "missing RAMQ must come back as null");
        assertFalse(slot(c, "Tremblay", "2026-11-02", "09:00").isOpen());
        assertTrue(slot(c, "Tremblay", "2026-11-02", "09:30").isOpen());
    }

    @Test
    void loadedObjectsAreShared() {
        run(c -> { });
        Clinic c = reload();
        // Identity Map: both Tremblay slots point at the same Professional object
        assertSame(slot(c, "Tremblay", "2026-11-02", "09:00").getProfessional(),
                slot(c, "Tremblay", "2026-11-02", "09:30").getProfessional());
        // the appointment and the resource pool hold the same allocation objects
        Appointment cote = c.getAppointments().find(2);
        assertSame(cote.getAllocations().get(0), c.getResources().getAllocations().get(0));
    }

    @Test
    void savingTwiceDoesNotDuplicateRows() {
        try (Database db = Database.inMemory()) {
            ClinicStore store = new ClinicStore(db);
            Clinic c = SampleData.load();
            store.save(c);
            store.save(c);
            assertEquals(13, store.count("availability_slot"));
            assertEquals(4, store.count("appointment"));
            assertEquals(2, store.count("resource_allocation"));
            assertEquals(6, store.count("resource_requirement"));
        }
    }

    // ------------------------------------------------------------------ data survives a restart

    @Test
    void bookingSurvivesRestartWithItsResources() {
        run(c -> {
            AppointmentController booking = new AppointmentController(c);
            booking.startBooking(Appointment.Channel.WALK_IN);
            booking.identifyPatient("DUBA87050805");
            booking.selectSlot(slot(c, "Pelletier", "2026-11-02", "11:00").getId(), "ECG");
            booking.confirmBooking();
        });

        Clinic c = reload();
        Appointment a = c.getAppointments().find(5);
        assertEquals(Appointment.Status.BOOKED, a.getStatus());
        assertEquals(Appointment.Channel.WALK_IN, a.getChannel());
        assertEquals("Alexandre Dubois", a.getPatient().getFullName());
        assertFalse(a.getSlot().isOpen());
        assertEquals(2, a.getAllocations().size());
        // ECG machine is busy at 10:00 (Côté) and 11:00 (Dubois): no ECG slot left that day
        assertTrue(new AvailabilitySearchController(c).searchAvailability(CARDIO_ECG).isEmpty());
    }

    @Test
    void newPatientWithoutRamqSurvivesRestartAndIdsContinue() {
        run(c -> {
            AppointmentController booking = new AppointmentController(c);
            booking.startBooking(Appointment.Channel.PHONE);
            booking.registerPatient("Lucas", "Martin", "514-555-0300", null, null);
            booking.selectSlot(slot(c, "Tremblay", "2026-11-02", "09:30").getId(), "Consultation");
            booking.confirmBooking();
        });
        Clinic c = run(clinic -> {
            AppointmentController booking = new AppointmentController(clinic);
            booking.startBooking(Appointment.Channel.PHONE);
            Patient p = booking.registerPatient("Léa", "Roy", "514-555-0301", "ROYL00010101", null);
            assertEquals(11, p.getId(), "ids continue after the highest saved id");
            booking.selectSlot(slot(clinic, "Tremblay", "2026-11-02", "10:00").getId(), "Consultation");
            assertEquals(6, booking.confirmBooking().getId());
            assertEquals("P7", clinic.addProfessional("Ana", "Lopez", "Dr.", "Pediatrics").getId());
        });
        Patient lucas = reload().getPatients().find("514-555-0300").orElseThrow();
        assertFalse(lucas.hasRamq());
        assertEquals(6, reload().getAppointments().getAll().stream().filter(Appointment::isBooked).count());
        assertEquals(7, c.getProfessionals().size());
    }

    @Test
    void cancelSurvivesRestartAndFreesSlotAndResources() {
        run(c -> new AppointmentController(c).cancelAppointment(2)); // Côté's ECG

        Clinic c = reload();
        assertEquals(Appointment.Status.CANCELLED, c.getAppointments().find(2).getStatus());
        assertTrue(c.getAppointments().find(2).getSlot().isOpen());
        assertTrue(c.getResources().getAllocations().isEmpty());
        assertEquals(3, new AvailabilitySearchController(c).searchAvailability(CARDIO_ECG).size());
    }

    @Test
    void slotChangingHandsInOneSessionCanBeSaved() {
        // Appointment #4 (Girard) leaves Roy 08:00, then appointment #1 (Lavoie) takes Roy 08:00,
        // all before one save. Rows are saved in id order, so #1 is written while the database
        // still shows #4 in that slot: the "one BOOKED appointment per slot" index must not trip.
        run(c -> { });   // first run: the database now holds #4 in Roy 08:00
        run(c -> {
            AppointmentController ctl = new AppointmentController(c);
            AvailabilitySlot roy8 = slot(c, "Roy", "2026-11-04", "08:00");
            ctl.startReschedule(4);
            ctl.selectNewSlot(slot(c, "Roy", "2026-11-04", "08:45").getId());
            ctl.confirmReschedule();
            ctl.startReschedule(1);
            ctl.selectNewSlot(roy8.getId());
            ctl.confirmReschedule();
        });
        Clinic c = reload();
        assertEquals("08:00", c.getAppointments().find(1).getTime().start().toString());
        assertEquals("Roy", c.getAppointments().find(1).getSlot().getProfessional().getLastName());
        assertEquals("08:45", c.getAppointments().find(4).getTime().start().toString());
        assertTrue(slot(c, "Tremblay", "2026-11-02", "09:00").isOpen());
    }

    @Test
    void rescheduledEcgMovesItsAllocationsInTheDatabase() {
        run(c -> {
            AppointmentController ctl = new AppointmentController(c);
            ctl.startReschedule(2);
            ctl.selectNewSlot(slot(c, "Bouchard", "2026-11-04", "14:00").getId());
            ctl.confirmReschedule();
        });
        Clinic c = reload();
        assertTrue(c.getResources().getAllocations().stream()
                .allMatch(a -> a.time().date().toString().equals("2026-11-04")));
        assertEquals(2, c.getResources().getAllocations().size());
    }

    // ------------------------------------------------------------------ the schema enforces the rules too

    @Test
    void databaseRejectsTwoBookedAppointmentsInOneSlot() {
        run(c -> { });
        try (Database db = Database.open(file.toString())) {
            assertThrows(DataAccessException.class, () -> db.inTransaction(conn -> conn.createStatement().executeUpdate(
                    "INSERT INTO appointment (id, channel, status, patient_id, slot_id, service_name) "
                            + "VALUES (99, 'PHONE', 'BOOKED', 5, 1, 'Consultation')")));
            // but a cancelled one may share the slot
            db.inTransaction(conn -> conn.createStatement().executeUpdate(
                    "INSERT INTO appointment (id, channel, status, patient_id, slot_id, service_name) "
                            + "VALUES (99, 'PHONE', 'CANCELLED', 5, 1, 'Consultation')"));
        }
    }

    @Test
    void databaseRejectsEndBeforeStartAndUnknownForeignKeys() {
        try (Database db = Database.inMemory()) {
            new ClinicStore(db).save(SampleData.load());
            assertThrows(DataAccessException.class, () -> db.inTransaction(conn -> conn.createStatement().executeUpdate(
                    "INSERT INTO availability_slot VALUES (99, 'P1', '2026-11-05', '10:00', '09:00', 'OPEN')")));
            assertThrows(DataAccessException.class, () -> db.inTransaction(conn -> conn.createStatement().executeUpdate(
                    "INSERT INTO availability_slot VALUES (99, 'P999', '2026-11-05', '09:00', '10:00', 'OPEN')")));
        }
    }

    @Test
    void failedSaveLeavesDatabaseUnchanged() {
        try (Database db = Database.inMemory()) {
            ClinicStore store = new ClinicStore(db);
            store.save(SampleData.load());
            assertThrows(DataAccessException.class, () -> db.inTransaction(conn -> {
                conn.createStatement().executeUpdate("DELETE FROM resource_allocation");
                conn.createStatement().executeUpdate("INSERT INTO patient (id) VALUES (1)"); // fails: NOT NULL
                return null;
            }));
            assertEquals(2, store.count("resource_allocation"), "the DELETE must have been rolled back");
        }
    }
}
