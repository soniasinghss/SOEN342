package clinic.persistence;

import java.util.HashMap;
import java.util.Map;

/**
 * Identity Map (Fowler): while loading, each row is turned into exactly one object,
 * so every foreign key that points at the same row resolves to the same instance
 * (e.g. two slots of Dr. Tremblay share one Professional object).
 */
public class IdentityMap<K, V> {
    private final String table;
    private final Map<K, V> map = new HashMap<>();

    public IdentityMap(String table) {
        this.table = table;
    }

    public void put(K key, V value) {
        map.put(key, value);
    }

    /** Returns the object for that key; a missing key means the database is inconsistent. */
    public V get(K key) {
        V v = map.get(key);
        if (v == null) {
            throw new DataAccessException("No " + table + " row with key " + key, null);
        }
        return v;
    }
}
