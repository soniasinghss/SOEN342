package clinic.persistence;

import clinic.domain.Clinic;
import clinic.domain.MedicalService;
import clinic.domain.Resource;
import clinic.domain.ResourceRequirement;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data Mapper: MedicalService <-> medical_service, with its ResourceRequirements
 * stored in the association table resource_requirement (Association Table Mapping).
 */
public class MedicalServiceMapper {

    public IdentityMap<String, MedicalService> loadAll(Connection c, Clinic clinic,
                                                       IdentityMap<String, Resource> resources) throws SQLException {
        Map<String, List<ResourceRequirement>> reqs = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT name FROM medical_service ORDER BY rowid");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) reqs.put(rs.getString("name"), new ArrayList<>());
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT service_name, resource_name, quantity FROM resource_requirement ORDER BY rowid");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                reqs.get(rs.getString("service_name")).add(
                        new ResourceRequirement(resources.get(rs.getString("resource_name")), rs.getInt("quantity")));
            }
        }
        IdentityMap<String, MedicalService> map = new IdentityMap<>("medical_service");
        reqs.forEach((name, list) -> map.put(name, clinic.addService(name, list)));
        return map;
    }

    public void save(Connection c, MedicalService s) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO medical_service (name) VALUES (?) ON CONFLICT(name) DO NOTHING")) {
            ps.setString(1, s.getName());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM resource_requirement WHERE service_name = ?")) {
            ps.setString(1, s.getName());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO resource_requirement (service_name, resource_name, quantity) VALUES (?, ?, ?)")) {
            for (ResourceRequirement r : s.getRequirements()) {
                ps.setString(1, s.getName());
                ps.setString(2, r.resource().getName());
                ps.setInt(3, r.quantity());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
