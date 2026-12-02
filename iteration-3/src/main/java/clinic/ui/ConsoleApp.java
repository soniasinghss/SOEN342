package clinic.ui;

import clinic.controller.AppointmentController;
import clinic.controller.CalendarExportController;
import clinic.domain.CalendarExportCriteria;
import clinic.domain.Referral;
import clinic.integration.ICal4jGateway;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import clinic.controller.AvailabilitySearchController;
import clinic.domain.Appointment;
import clinic.domain.AvailabilitySlot;
import clinic.domain.BookingException;
import clinic.domain.Clinic;
import clinic.domain.MedicalService;
import clinic.domain.Patient;
import clinic.domain.ResourceRequirement;
import clinic.domain.SearchCriteria;
import clinic.persistence.ClinicStore;
import clinic.persistence.DataAccessException;
import clinic.persistence.Database;

import java.io.PrintStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;

/**
 * Text UI for the booking PoC (the "clerk's screen"). It only calls controller
 * system operations, never the domain directly (except to display results).
 *
 * Data is kept in SQLite (clinic.db by default): it is loaded at start-up and
 * saved after every successful operation.
 *
 *   mvn -q compile exec:java                                interactive menu, clinic.db
 *   mvn -q compile exec:java -Dexec.args="--db other.db"    another database file
 *   mvn -q compile exec:java -Dexec.args=--reset            wipe the file, reload sample data
 *   mvn -q compile exec:java -Dexec.args=--demo             scripted walkthrough (in-memory DB)
 */
public class ConsoleApp {
    private final Clinic clinic;
    private final ClinicStore store;
    private final AppointmentController booking;
    private final AvailabilitySearchController search;
    private final CalendarExportController calendarExport;
    private final Scanner in;
    private final PrintStream out;

    public ConsoleApp(Clinic clinic, ClinicStore store, Scanner in, PrintStream out) {
        this.clinic = clinic;
        this.store = store;
        this.booking = new AppointmentController(clinic);
        this.search = new AvailabilitySearchController(clinic);
        this.calendarExport = new CalendarExportController(clinic, new ICal4jGateway());
        this.in = in;
        this.out = out;
    }

    public static void main(String[] args) {
        List<String> opts = List.of(args);
        if (opts.contains("--demo")) {
            try (Database db = Database.inMemory()) {
                Demo.run(SampleData.load(), new ClinicStore(db), System.out);
            }
            return;
        }
        int i = opts.indexOf("--db");
        String path = (i >= 0 && i + 1 < opts.size()) ? opts.get(i + 1) : "clinic.db";
        if (opts.contains("--reset")) {
            new java.io.File(path).delete();
        }
        try (Database db = Database.open(path)) {
            ClinicStore store = new ClinicStore(db);
            Clinic clinic = store.load();
            if (clinic.isEmpty()) {
                System.out.println("New database " + path + ": loading sample data.");
                clinic = SampleData.load();
                store.save(clinic);
            } else {
                System.out.println("Loaded " + path + ".");
            }
            new ConsoleApp(clinic, store, new Scanner(System.in), System.out).run();
        }
    }

    public void run() {
        out.println("=== Clinic - Booking & Search Availability (SQLite) ===");
        while (true) {
            out.println();
            out.println("1) Search availability   2) Book appointment   3) Reschedule");
            out.println("4) Cancel appointment    5) List appointments  6) Database status");
            out.println("7) Export calendar (.ics)");
            out.println("0) Exit");
            String choice = ask("> ");
            try {
                switch (choice) {
                    case "1" -> searchFlow();
                    case "2" -> bookFlow();
                    case "3" -> rescheduleFlow();
                    case "4" -> cancelFlow();
                    case "5" -> clinic.getAppointments().getAll().forEach(out::println);
                    case "6" -> printStatus();
                    case "7" -> calendarExportFlow();
                    case "0" -> { return; }
                    default -> out.println("Unknown option");
                }
                if (choice.matches("[2-4]")) {
                    store.save(clinic);   // persist after every operation that changes data
                }
            } catch (BookingException | IllegalArgumentException | java.time.DateTimeException e) {
                out.println("! " + e.getMessage());
                store.save(clinic);       // e.g. a patient registered before the booking failed
            } catch (DataAccessException e) {
                out.println("! Could not save to the database: " + e.getMessage());
            }
        }
    }

    private List<AvailabilitySlot> searchFlow() {
        out.println("Leave a field empty to skip it.");
        String specialty = blankToNull(ask("Specialty: "));
        String professional = blankToNull(ask("Professional name: "));
        String from = blankToNull(ask("From date (yyyy-mm-dd): "));
        String to = blankToNull(ask("To date (yyyy-mm-dd): "));
        out.println("Services: " + clinic.getServices().stream().map(MedicalService::getName).toList());
        String service = blankToNull(ask("Service (filters on resources): "));
        SearchCriteria c = new SearchCriteria(specialty, professional,
                from == null ? null : LocalDate.parse(from), to == null ? null : LocalDate.parse(to), service);
        List<AvailabilitySlot> slots = search.searchAvailability(c);
        if (slots.isEmpty()) out.println("No availability matches.");
        slots.forEach(s -> out.println("  " + s));
        return slots;
    }

    private void bookFlow() {
        String ch = ask("Walk-in (W) or phone (P)? ").trim().toUpperCase();
        booking.startBooking(ch.startsWith("P") ? Appointment.Channel.PHONE : Appointment.Channel.WALK_IN);

        String key = ask("Patient RAMQ no. or telephone: ");
        Optional<Patient> found = booking.identifyPatient(key);
        if (found.isPresent()) {
            out.println("Patient: " + found.get());
        } else {
            out.println("New patient.");
            Patient p = booking.registerPatient(ask("First name: "), ask("Last name: "),
                    ask("Telephone: "), blankToNull(ask("RAMQ no. (empty if none): ")),
                    blankToNull(ask("Insurance (empty if none): ")));
            out.println("Registered " + p);
        }

        // Iteration III: capture referral details for future filtering and persistence.
        String referralType = blankToNull(ask("Referral type (blank if none): "));
        if (referralType != null) {
            booking.recordReferral(new Referral(referralType, ask("Referring professional: "),
                    blankToNull(ask("Requested specialty: ")), blankToNull(ask("Requested professional: "))));
        }
        searchFlow();
        int slotId = Integer.parseInt(ask("Slot # to book: ").trim());
        String service = ask("Service [Consultation]: ");
        List<ResourceRequirement> reqs = booking.selectSlot(slotId, service.isBlank() ? "Consultation" : service);
        out.println(reqs.isEmpty() ? "No extra resources needed." : "Will reserve: " + reqs);

        if (ask("Confirm booking? (y/n) ").trim().equalsIgnoreCase("y")) {
            out.println("Booked: " + booking.confirmBooking());
        } else {
            out.println("Booking abandoned.");
        }
    }

    private void rescheduleFlow() {
        if (!listPatientAppointments()) return;
        Appointment a = booking.startReschedule(Integer.parseInt(ask("Appointment # to move: ").trim()));
        out.println("Moving " + a);
        searchFlow();
        AvailabilitySlot s = booking.selectNewSlot(Integer.parseInt(ask("New slot #: ").trim()));
        if (ask("Move to " + s.getTime() + "? (y/n) ").trim().equalsIgnoreCase("y")) {
            out.println("Rescheduled: " + booking.confirmReschedule());
        }
    }

    private void cancelFlow() {
        if (!listPatientAppointments()) return;
        int id = Integer.parseInt(ask("Appointment # to cancel: ").trim());
        if (ask("Cancel appointment #" + id + "? (y/n) ").trim().equalsIgnoreCase("y")) {
            AvailabilitySlot freed = booking.cancelAppointment(id);
            out.println("Cancelled. Slot is open again: " + freed);
        }
    }

    private boolean listPatientAppointments() {
        List<Appointment> appts = booking.findAppointments(ask("Patient RAMQ no. or telephone: "));
        if (appts.isEmpty()) {
            out.println("This patient has no booked appointments.");
            return false;
        }
        appts.forEach(a -> out.println("  " + a));
        return true;
    }

    private void calendarExportFlow() {
        out.println("1) Professional  2) Patient  3) Referral type  0) Back");
        try {
            CalendarExportCriteria.FilterType type;
            switch (ask("> ").trim()) {
                case "1" -> {
                    type = CalendarExportCriteria.FilterType.PROFESSIONAL;
                    clinic.getProfessionals().forEach(p -> out.println(p.getId() + " - " + p.getFullName()));
                }
                case "2" -> {
                    type = CalendarExportCriteria.FilterType.PATIENT;
                    clinic.getPatients().getAll().forEach(p -> out.println(p.getId() + " - " + p.getFullName()));
                }
                case "3" -> type = CalendarExportCriteria.FilterType.REFERRAL_TYPE;
                case "0" -> { return; }
                default -> { out.println("Invalid filter"); return; }
            }
            String value = ask("Filter ID or referral type: ");
            String date = ask("Start date (yyyy-mm-dd, blank for today): ").trim();
            CalendarExportCriteria criteria = new CalendarExportCriteria(type, value,
                    date.isEmpty() ? null : LocalDate.parse(date));
            String name = ask("Output filename [appointments.ics]: ").trim();
            Path path = Path.of(name.isEmpty() ? "appointments.ics" : name);
            if (Files.exists(path) && !ask("Overwrite? (y/n): ").trim().equalsIgnoreCase("y")) return;
            int count = calendarExport.exportAppointments(criteria, path);
            out.println(count == 0 ? "No matching booked appointments." :
                    "Exported " + count + " appointment(s) to " + path.toAbsolutePath());
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException e) {
            out.println("Export failed: " + e.getMessage());
        }
    }

    private void printStatus() {
        for (String t : List.of("professional", "availability_slot", "patient", "resource", "medical_service",
                "resource_requirement", "appointment", "resource_allocation")) {
            out.printf("  %-22s %d rows%n", t, store.count(t));
        }
    }

    private String ask(String prompt) {
        out.print(prompt);
        return in.hasNextLine() ? in.nextLine() : "0";
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
