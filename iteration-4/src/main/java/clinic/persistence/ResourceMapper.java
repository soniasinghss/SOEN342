package clinic.persistence;

import clinic.domain.Clinic;
import clinic.domain.Resource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Data Mapper: Resource <-> table resource. */
public class ResourceMapper {

    public IdentityMap<String, Resource> loadAll(Connection c, Clinic clinic) throws SQLException {
        IdentityMap<String, Resource> map = new IdentityMap<>("resource");
        try (PreparedStatement ps = c.prepareStatement("SELECT name, kind, capacity FROM resource ORDER BY rowid");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Resource r = clinic.getResources().addResource(
                        rs.getString("name"), Resource.Kind.valueOf(rs.getString("kind")), rs.getInt("capacity"));
                map.put(r.getName(), r);
            }
        }
        return map;
    }

    public void save(Connection c, Resource r) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO resource (name, kind, capacity) VALUES (?, ?, ?)
                ON CONFLICT(name) DO UPDATE SET kind = excluded.kind, capacity = excluded.capacity""")) {
            ps.setString(1, r.getName());
            ps.setString(2, r.getKind().name());
            ps.setInt(3, r.getCapacity());
            ps.executeUpdate();
        }
    }
}
