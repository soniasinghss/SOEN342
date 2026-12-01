package clinic.persistence;

import clinic.domain.Clinic;
import clinic.domain.Professional;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Data Mapper: Professional <-> table professional. */
public class ProfessionalMapper {

    public IdentityMap<String, Professional> loadAll(Connection c, Clinic clinic) throws SQLException {
        IdentityMap<String, Professional> map = new IdentityMap<>("professional");
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, first_name, last_name, title, specialty FROM professional ORDER BY rowid");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Professional p = new Professional(rs.getString("id"), rs.getString("first_name"),
                        rs.getString("last_name"), rs.getString("title"), rs.getString("specialty"));
                clinic.restoreProfessional(p);
                map.put(p.getId(), p);
            }
        }
        return map;
    }

    public void save(Connection c, Professional p) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO professional (id, first_name, last_name, title, specialty) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET first_name = excluded.first_name, last_name = excluded.last_name,
                    title = excluded.title, specialty = excluded.specialty""")) {
            ps.setString(1, p.getId());
            ps.setString(2, p.getFirstName());
            ps.setString(3, p.getLastName());
            ps.setString(4, p.getTitle());
            ps.setString(5, p.getSpecialty());
            ps.executeUpdate();
        }
    }
}
