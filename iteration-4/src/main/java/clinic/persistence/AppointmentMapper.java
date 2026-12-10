package clinic.persistence;

import clinic.domain.Appointment;
import clinic.domain.Referral;
import clinic.domain.AvailabilitySlot;
import clinic.domain.Clinic;
import clinic.domain.MedicalService;
import clinic.domain.Patient;
import clinic.domain.Resource;
import clinic.domain.ResourceAllocation;
import clinic.domain.TimeSlot;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Data Mapper: Appointment <-> appointment, plus its ResourceAllocations in
 * resource_allocation (Dependent Mapping: allocations are owned by the appointment,
 * so they are saved, replaced and loaded together with it).
 * PENDING appointments (a booking still in progress) are never saved.
 */
public class AppointmentMapper {

    public void loadAll(Connection c, Clinic clinic,
                        IdentityMap<Integer, Patient> patients,
                        IdentityMap<Integer, AvailabilitySlot> slots,
                        IdentityMap<String, MedicalService> services,
                        IdentityMap<String, Resource> resources) throws SQLException {
        // Iteration III: load referral data without changing existing appointment rows.
        Map<Integer, Referral> referrals = new HashMap<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM appointment_referral")) {
            while (rs.next()) referrals.put(rs.getInt("appointment_id"), new Referral(
                    rs.getString("type"), rs.getString("referring_professional"),
                    rs.getString("requested_specialty"), rs.getString("requested_professional")));
        }
        Map<Integer, List<ResourceAllocation>> allocs = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT appointment_id, resource_name, quantity, alloc_date, start_time, end_time
                FROM resource_allocation ORDER BY id""");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                allocs.computeIfAbsent(rs.getInt("appointment_id"), k -> new ArrayList<>())
                        .add(new ResourceAllocation(resources.get(rs.getString("resource_name")), rs.getInt("quantity"),
                                TimeSlot.of(rs.getString("alloc_date"), rs.getString("start_time"),
                                        rs.getString("end_time"))));
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, channel, status, patient_id, slot_id, service_name FROM appointment ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("id");
                Appointment.Status status = Appointment.Status.valueOf(rs.getString("status"));
                List<ResourceAllocation> mine = allocs.getOrDefault(id, List.of());
                Appointment a = Appointment.restore(id,
                        Appointment.Channel.valueOf(rs.getString("channel")), status,
                        patients.get(rs.getInt("patient_id")), slots.get(rs.getInt("slot_id")),
                        services.get(rs.getString("service_name")), mine, referrals.get(id));
                // the pool and the appointment must share the same allocation objects
                if (status == Appointment.Status.BOOKED) {
                    a.getAllocations().forEach(clinic.getResources()::restoreAllocation);
                }
                clinic.getAppointments().restore(a);
            }
        }
    }

    /**
     * Saves every appointment. Step 1 temporarily marks all saved rows CANCELLED, so the
     * "one BOOKED appointment per slot" index cannot fail half-way when a slot changed hands
     * (e.g. A rescheduled away from slot 3, then B booked slot 3). Step 2 writes the real values.
     * Both steps run in the caller's transaction, so nobody ever sees step 1.
     */
    public void saveAll(Connection c, List<Appointment> appointments) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE appointment SET status = 'CANCELLED'");
        }
        for (Appointment a : appointments) {
            if (a.getStatus() != Appointment.Status.PENDING) {
                save(c, a);
            }
        }
    }

    private void save(Connection c, Appointment a) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO appointment (id, channel, status, patient_id, slot_id, service_name)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET status = excluded.status, slot_id = excluded.slot_id,
                    patient_id = excluded.patient_id, service_name = excluded.service_name""")) {
            ps.setInt(1, a.getId());
            ps.setString(2, a.getChannel().name());
            ps.setString(3, a.getStatus().name());
            ps.setInt(4, a.getPatient().getId());
            ps.setInt(5, a.getSlot().getId());
            ps.setString(6, a.getService().getName());
            ps.executeUpdate();
        }
        // Save the optional dependent referral in the same transaction as the appointment.
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM appointment_referral WHERE appointment_id = ?")) {
            ps.setInt(1, a.getId());
            ps.executeUpdate();
        }
        if (a.getReferral() != null) {
            Referral r = a.getReferral();
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO appointment_referral VALUES (?, ?, ?, ?, ?)")) {
                ps.setInt(1, a.getId());
                ps.setString(2, r.type());
                ps.setString(3, r.referringProfessional());
                ps.setString(4, r.requestedSpecialty());
                ps.setString(5, r.requestedProfessional());
                ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM resource_allocation WHERE appointment_id = ?")) {
            ps.setInt(1, a.getId());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO resource_allocation (appointment_id, resource_name, quantity, alloc_date, start_time, end_time)
                VALUES (?, ?, ?, ?, ?, ?)""")) {
            for (ResourceAllocation r : a.getAllocations()) {
                ps.setInt(1, a.getId());
                ps.setString(2, r.resource().getName());
                ps.setInt(3, r.quantity());
                ps.setString(4, r.time().date().toString());
                ps.setString(5, r.time().start().toString());
                ps.setString(6, r.time().end().toString());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
