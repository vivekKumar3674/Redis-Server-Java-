import java.util.*;
import java.util.regex.Pattern;

/** Runs a command against the DataStore and returns a RESP-encoded reply. */
public class CommandExecutor {
    private final DataStore store;
    private final AppendOnlyFile aof;      // may be null (no persistence)

    public CommandExecutor(DataStore store, AppendOnlyFile aof) {
        this.store = store;
        this.aof = aof;
    }

    /** replay = true while loading the AOF file (so we don't log again). */
    public String execute(List<String> a, boolean replay) {
        if (a.isEmpty()) return RespWriter.error("ERR empty command");
        String cmd = a.get(0).toUpperCase();
        try {
            switch (cmd) {
                case "PING":
                    return a.size() > 1 ? RespWriter.bulk(a.get(1)) : RespWriter.simple("PONG");
                case "ECHO":
                    return a.size() != 2 ? arity(cmd) : RespWriter.bulk(a.get(1));
                case "COMMAND":                       // redis-cli sends this on connect
                    return RespWriter.array(Collections.emptyList());
                case "SET":      return set(a, replay);
                case "GET":      return get(a);
                case "DEL":      return del(a, replay);
                case "EXISTS":   return exists(a);
                case "EXPIRE":   return expire(a, replay);
                case "PEXPIREAT":return pexpireat(a, replay);
                case "TTL":      return ttl(a);
                case "PERSIST":  return persist(a, replay);
                case "INCR":     return incr(a, 1, replay);
                case "DECR":     return incr(a, -1, replay);
                case "LPUSH":    return push(a, true, replay);
                case "RPUSH":    return push(a, false, replay);
                case "LRANGE":   return lrange(a);
                case "LLEN":     return llen(a);
                case "KEYS":     return keys(a);
                case "DBSIZE":   return RespWriter.integer(store.size());
                case "FLUSHALL":
                    store.clear();
                    log(replay, "FLUSHALL");
                    return RespWriter.simple("OK");
                default:
                    return RespWriter.error("ERR unknown command '" + a.get(0) + "'");
            }
        } catch (DataStore.WrongTypeException e) {
            return RespWriter.error("WRONGTYPE Operation against a key holding the wrong kind of value");
        } catch (NumberFormatException e) {
            return RespWriter.error("ERR value is not an integer or out of range");
        } catch (ArithmeticException e) {
            return RespWriter.error("ERR increment or decrement would overflow");
        } catch (RuntimeException e) {
            return RespWriter.error("ERR internal error: " + e);
        }
    }

    // ---------- helpers ----------
    private String arity(String cmd) {
        return RespWriter.error("ERR wrong number of arguments for '" + cmd.toLowerCase() + "' command");
    }

    private void log(boolean replay, String... parts) {
        if (!replay && aof != null) aof.append(Arrays.asList(parts));
    }

    // ---------- commands ----------
    // SET key value [EX seconds | PX millis | PXAT epochMillis]
    private String set(List<String> a, boolean replay) {
        if (a.size() < 3) return arity("SET");
        String key = a.get(1), value = a.get(2);
        long now = System.currentTimeMillis();
        long expireAt = -1;
        for (int i = 3; i < a.size(); i += 2) {
            if (i + 1 >= a.size()) return RespWriter.error("ERR syntax error");
            String opt = a.get(i).toUpperCase();
            long n = Long.parseLong(a.get(i + 1));
            switch (opt) {
                case "EX":
                    if (n <= 0) return RespWriter.error("ERR invalid expire time in 'set' command");
                    expireAt = now + n * 1000;
                    break;
                case "PX":
                    if (n <= 0) return RespWriter.error("ERR invalid expire time in 'set' command");
                    expireAt = now + n;
                    break;
                case "PXAT":
                    expireAt = n;
                    break;
                default:
                    return RespWriter.error("ERR syntax error");
            }
        }
        if (expireAt != -1 && expireAt <= now) {
            store.delete(key);                                   // already expired (AOF replay)
        } else {
            store.set(key, value);
            if (expireAt != -1) store.setExpireAt(key, expireAt);
        }
        if (expireAt != -1) log(replay, "SET", key, value, "PXAT", String.valueOf(expireAt));
        else log(replay, "SET", key, value);
        return RespWriter.simple("OK");
    }

    private String get(List<String> a) {
        if (a.size() != 2) return arity("GET");
        Object v = store.get(a.get(1));
        if (v == null) return RespWriter.bulk(null);
        if (!(v instanceof String)) throw new DataStore.WrongTypeException();
        return RespWriter.bulk((String) v);
    }

    private String del(List<String> a, boolean replay) {
        if (a.size() < 2) return arity("DEL");
        int count = 0;
        for (int i = 1; i < a.size(); i++) if (store.delete(a.get(i))) count++;
        if (count > 0) log(replay, a.toArray(new String[0]));
        return RespWriter.integer(count);
    }

    private String exists(List<String> a) {
        if (a.size() < 2) return arity("EXISTS");
        int count = 0;
        for (int i = 1; i < a.size(); i++) if (store.exists(a.get(i))) count++;
        return RespWriter.integer(count);
    }

    private String expire(List<String> a, boolean replay) {
        if (a.size() != 3) return arity("EXPIRE");
        String key = a.get(1);
        long seconds = Long.parseLong(a.get(2));
        if (!store.exists(key)) return RespWriter.integer(0);
        if (seconds <= 0) {
            store.delete(key);
            log(replay, "DEL", key);
            return RespWriter.integer(1);
        }
        long at = System.currentTimeMillis() + seconds * 1000;
        store.setExpireAt(key, at);
        log(replay, "PEXPIREAT", key, String.valueOf(at));
        return RespWriter.integer(1);
    }

    private String pexpireat(List<String> a, boolean replay) {
        if (a.size() != 3) return arity("PEXPIREAT");
        String key = a.get(1);
        long at = Long.parseLong(a.get(2));
        if (!store.exists(key)) return RespWriter.integer(0);
        if (at <= System.currentTimeMillis()) store.delete(key);
        else store.setExpireAt(key, at);
        log(replay, "PEXPIREAT", key, String.valueOf(at));
        return RespWriter.integer(1);
    }

    private String ttl(List<String> a) {
        if (a.size() != 2) return arity("TTL");
        long ms = store.ttlMillis(a.get(1));
        return RespWriter.integer(ms < 0 ? ms : (ms + 999) / 1000);
    }

    private String persist(List<String> a, boolean replay) {
        if (a.size() != 2) return arity("PERSIST");
        boolean changed = store.persist(a.get(1));
        if (changed) log(replay, "PERSIST", a.get(1));
        return RespWriter.integer(changed ? 1 : 0);
    }

    private String incr(List<String> a, long delta, boolean replay) {
        if (a.size() != 2) return arity(a.get(0));
        long result = store.incrBy(a.get(1), delta);
        log(replay, a.get(0).toUpperCase(), a.get(1));
        return RespWriter.integer(result);
    }

    // LPUSH / RPUSH key v1 v2 ...
    private String push(List<String> a, boolean left, boolean replay) {
        if (a.size() < 3) return arity(a.get(0));
        LinkedList<String> list = store.getList(a.get(1), true);
        int size;
        synchronized (list) {
            for (int i = 2; i < a.size(); i++) {
                if (left) list.addFirst(a.get(i)); else list.addLast(a.get(i));
            }
            size = list.size();
        }
        log(replay, a.toArray(new String[0]));
        return RespWriter.integer(size);
    }

    private String lrange(List<String> a) {
        if (a.size() != 4) return arity("LRANGE");
        long start = Long.parseLong(a.get(2)), stop = Long.parseLong(a.get(3));
        LinkedList<String> list = store.getList(a.get(1), false);
        if (list == null) return RespWriter.array(Collections.emptyList());
        List<String> copy;
        synchronized (list) { copy = new ArrayList<>(list); }
        int n = copy.size();
        if (start < 0) start = n + start;
        if (stop < 0) stop = n + stop;
        if (start < 0) start = 0;
        if (stop >= n) stop = n - 1;
        if (start > stop || start >= n) return RespWriter.array(Collections.emptyList());
        return RespWriter.array(copy.subList((int) start, (int) stop + 1));
    }

    private String llen(List<String> a) {
        if (a.size() != 2) return arity("LLEN");
        LinkedList<String> list = store.getList(a.get(1), false);
        if (list == null) return RespWriter.integer(0);
        synchronized (list) { return RespWriter.integer(list.size()); }
    }

    // KEYS pattern  (supports * and ?)
    private String keys(List<String> a) {
        if (a.size() != 2) return arity("KEYS");
        StringBuilder rx = new StringBuilder();
        for (char c : a.get(1).toCharArray()) {
            if (c == '*') rx.append(".*");
            else if (c == '?') rx.append('.');
            else rx.append(Pattern.quote(String.valueOf(c)));
        }
        Pattern p = Pattern.compile(rx.toString(), Pattern.DOTALL);
        List<String> out = new ArrayList<>();
        for (String k : store.keys()) if (p.matcher(k).matches()) out.add(k);
        return RespWriter.array(out);
    }
}
