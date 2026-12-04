import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory storage.
 * Values are either String or LinkedList<String>.
 * Expiry times (epoch millis) are kept in a separate map.
 * Expired keys are removed lazily on access AND by a background cleaner (purgeExpired).
 */
public class DataStore {
    public static class WrongTypeException extends RuntimeException { }

    private final ConcurrentHashMap<String, Object> map = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> expiry = new ConcurrentHashMap<>();

    private void expireIfNeeded(String key) {
        Long at = expiry.get(key);
        if (at != null && at <= System.currentTimeMillis()) {
            if (expiry.remove(key, at)) map.remove(key);
        }
    }

    public Object get(String key) {
        expireIfNeeded(key);
        return map.get(key);
    }

    public void set(String key, Object value) {
        map.put(key, value);
        expiry.remove(key);               // a plain SET clears any old TTL
    }

    public boolean delete(String key) {
        expireIfNeeded(key);
        expiry.remove(key);
        return map.remove(key) != null;
    }

    public boolean exists(String key) {
        expireIfNeeded(key);
        return map.containsKey(key);
    }

    // ---------- expiry ----------
    public boolean setExpireAt(String key, long epochMillis) {
        if (!exists(key)) return false;
        expiry.put(key, epochMillis);
        return true;
    }

    /** -2 = no such key, -1 = no expiry, otherwise milliseconds left. */
    public long ttlMillis(String key) {
        if (!exists(key)) return -2;
        Long at = expiry.get(key);
        if (at == null) return -1;
        return Math.max(0, at - System.currentTimeMillis());
    }

    public boolean persist(String key) {
        if (!exists(key)) return false;
        return expiry.remove(key) != null;
    }

    /** Called by the background thread. Returns how many keys were removed. */
    public int purgeExpired() {
        int removed = 0;
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : expiry.entrySet()) {
            if (e.getValue() <= now && expiry.remove(e.getKey(), e.getValue())) {
                map.remove(e.getKey());
                removed++;
            }
        }
        return removed;
    }

    // ---------- numbers ----------
    public long incrBy(String key, long delta) {
        expireIfNeeded(key);
        AtomicLong result = new AtomicLong();
        map.compute(key, (k, v) -> {      // compute() is atomic per key
            long current = 0;
            if (v != null) {
                if (!(v instanceof String)) throw new WrongTypeException();
                current = Long.parseLong((String) v);
            }
            long next = Math.addExact(current, delta);
            result.set(next);
            return String.valueOf(next);
        });
        return result.get();
    }

    // ---------- lists ----------
    @SuppressWarnings("unchecked")
    public LinkedList<String> getList(String key, boolean create) {
        expireIfNeeded(key);
        Object v = create ? map.computeIfAbsent(key, k -> new LinkedList<String>()) : map.get(key);
        if (v == null) return null;
        if (!(v instanceof LinkedList)) throw new WrongTypeException();
        return (LinkedList<String>) v;
    }

    // ---------- misc ----------
    public List<String> keys() {
        purgeExpired();
        return new ArrayList<>(map.keySet());
    }

    public int size() {
        purgeExpired();
        return map.size();
    }

    public void clear() {
        map.clear();
        expiry.clear();
    }
}
