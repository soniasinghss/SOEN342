package clinic.persistence;

import clinic.domain.Clinic;
import clinic.domain.Patient;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Data Mapper: Patient <-> table patient. RAMQ number and insurance may be NULL. */
public class PatientMapper {

    public IdentityMap<Integer, Patient> loadAll(Connection c, Clinic clinic) throws SQLException {
        IdentityMap<Integer, Patient> map = new IdentityMap<>("patient");
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, first_name, last_name, telephone, ramq_no, insurance FROM patient ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Patient p = new Patient(rs.getInt("id"), rs.getString("first_name"), rs.getString("last_name"),
                        rs.getString("telephone"), rs.getString("ramq_no"), rs.getString("insurance"));
                clinic.getPatients().restore(p);
                map.put(p.getId(), p);
            }
        }
        return map;
    }

    public void save(Connection c, Patient p) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO patient (id, first_name, last_name, telephone, ramq_no, insurance)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET first_name = excluded.first_name, last_name = excluded.last_name,
                    telephone = excluded.telephone, ramq_no = excluded.ramq_no, insurance = excluded.insurance""")) {
            ps.setInt(1, p.getId());
            ps.setString(2, p.getFirstName());
            ps.setString(3, p.getLastName());
            ps.setString(4, p.getTelephone());
            ps.setString(5, p.getRamqNo());      // setString(null) stores SQL NULL
            ps.setString(6, p.getInsurance());
            ps.executeUpdate();
        }
    }
}
