package clinic.persistence;

import clinic.domain.AvailabilitySlot;
import clinic.domain.Clinic;
import clinic.domain.Professional;
import clinic.domain.TimeSlot;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Data Mapper: AvailabilitySlot <-> availability_slot.
 * The TimeSlot value object is stored as three columns (Embedded Value);
 * the professional is a foreign key (Foreign Key Mapping).
 */
public class AvailabilitySlotMapper {

    public IdentityMap<Integer, AvailabilitySlot> loadAll(Connection c, Clinic clinic,
                                                          IdentityMap<String, Professional> professionals)
            throws SQLException {
        IdentityMap<Integer, AvailabilitySlot> map = new IdentityMap<>("availability_slot");
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, professional_id, slot_date, start_time, end_time, status
                FROM availability_slot ORDER BY id""");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                AvailabilitySlot s = new AvailabilitySlot(rs.getInt("id"),
                        professionals.get(rs.getString("professional_id")),
                        TimeSlot.of(rs.getString("slot_date"), rs.getString("start_time"), rs.getString("end_time")),
                        AvailabilitySlot.Status.valueOf(rs.getString("status")));
                clinic.getSchedule().restoreSlot(s);
                map.put(s.getId(), s);
            }
        }
        return map;
    }

    public void save(Connection c, AvailabilitySlot s) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO availability_slot (id, professional_id, slot_date, start_time, end_time, status)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET status = excluded.status""")) {
            ps.setInt(1, s.getId());
            ps.setString(2, s.getProfessional().getId());
            ps.setString(3, s.getTime().date().toString());
            ps.setString(4, s.getTime().start().toString());
            ps.setString(5, s.getTime().end().toString());
            ps.setString(6, s.getStatus().name());
            ps.executeUpdate();
        }
    }
}
