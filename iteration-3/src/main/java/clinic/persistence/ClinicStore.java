package clinic.persistence;

import clinic.domain.AvailabilitySlot;
import clinic.domain.Clinic;
import clinic.domain.MedicalService;
import clinic.domain.Patient;
import clinic.domain.Professional;
import clinic.domain.Resource;

import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Facade over the data mappers: the rest of the system only calls load() and save().
 * Tables are read/written in foreign-key order: resources, services, professionals,
 * slots, patients, appointments (+ allocations).
 */
public class ClinicStore {
    private final Database db;
    private final ResourceMapper resourceMapper = new ResourceMapper();
    private final MedicalServiceMapper serviceMapper = new MedicalServiceMapper();
    private final ProfessionalMapper professionalMapper = new ProfessionalMapper();
    private final AvailabilitySlotMapper slotMapper = new AvailabilitySlotMapper();
    private final PatientMapper patientMapper = new PatientMapper();
    private final AppointmentMapper appointmentMapper = new AppointmentMapper();

    public ClinicStore(Database db) {
        this.db = db;
    }

    /** Builds a Clinic from the database (an empty Clinic if the database is new). */
    public Clinic load() {
        return db.query(c -> {
            Clinic clinic = new Clinic();
            IdentityMap<String, Resource> resources = resourceMapper.loadAll(c, clinic);
            IdentityMap<String, MedicalService> services = serviceMapper.loadAll(c, clinic, resources);
            IdentityMap<String, Professional> professionals = professionalMapper.loadAll(c, clinic);
            IdentityMap<Integer, AvailabilitySlot> slots = slotMapper.loadAll(c, clinic, professionals);
            IdentityMap<Integer, Patient> patients = patientMapper.loadAll(c, clinic);
            appointmentMapper.loadAll(c, clinic, patients, slots, services, resources);
            return clinic;
        });
    }

    /** Writes the whole clinic in one transaction (inserts new rows, updates changed ones). */
    public void save(Clinic clinic) {
        db.inTransaction(c -> {
            for (Resource r : clinic.getResources().getResources()) resourceMapper.save(c, r);
            for (MedicalService s : clinic.getServices()) serviceMapper.save(c, s);
            for (Professional p : clinic.getProfessionals()) professionalMapper.save(c, p);
            for (AvailabilitySlot s : clinic.getSchedule().getAllSlots()) slotMapper.save(c, s);
            for (Patient p : clinic.getPatients().getAll()) patientMapper.save(c, p);
            appointmentMapper.saveAll(c, clinic.getAppointments().getAll());
            return null;
        });
    }

    /** Row count of a table (for tests and the "database status" menu). */
    public int count(String table) {
        if (!table.matches("[a-z_]+")) throw new IllegalArgumentException(table);
        return db.query(c -> {
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }
}
