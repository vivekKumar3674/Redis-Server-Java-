import java.nio.file.*;
import java.util.*;

/** Simple dependency-free tests. Run: java -cp out Tests */
public class Tests {
    static int passed = 0, failed = 0;

    static void check(String name, Object expected, Object actual) {
        if (Objects.equals(expected, actual)) { passed++; System.out.println("PASS  " + name); }
        else {
            failed++;
            System.out.println("FAIL  " + name + "\n  expected: " + esc(expected) + "\n  actual:   " + esc(actual));
        }
    }

    static String esc(Object o) { return String.valueOf(o).replace("\r\n", "\\r\\n"); }

    static String run(CommandExecutor ex, String... args) { return ex.execute(Arrays.asList(args), false); }

    public static void main(String[] args) throws Exception {
        CommandExecutor ex = new CommandExecutor(new DataStore(), null);

        check("PING", "+PONG\r\n", run(ex, "PING"));
        check("SET", "+OK\r\n", run(ex, "SET", "name", "Ali"));
        check("GET", "$3\r\nAli\r\n", run(ex, "GET", "name"));
        check("GET missing", "$-1\r\n", run(ex, "GET", "nope"));
        check("EXISTS yes", ":1\r\n", run(ex, "EXISTS", "name"));
        check("DEL", ":1\r\n", run(ex, "DEL", "name"));
        check("EXISTS no", ":0\r\n", run(ex, "EXISTS", "name"));
        check("unknown cmd", true, run(ex, "FOO").startsWith("-ERR unknown"));

        check("INCR 1", ":1\r\n", run(ex, "INCR", "c"));
        check("INCR 2", ":2\r\n", run(ex, "INCR", "c"));
        check("DECR", ":1\r\n", run(ex, "DECR", "c"));
        run(ex, "SET", "x", "abc");
        check("INCR non-integer", true, run(ex, "INCR", "x").startsWith("-ERR"));

        check("RPUSH", ":3\r\n", run(ex, "RPUSH", "l", "a", "b", "c"));
        check("LPUSH", ":4\r\n", run(ex, "LPUSH", "l", "z"));
        check("LRANGE", "*4\r\n$1\r\nz\r\n$1\r\na\r\n$1\r\nb\r\n$1\r\nc\r\n", run(ex, "LRANGE", "l", "0", "-1"));
        check("LLEN", ":4\r\n", run(ex, "LLEN", "l"));
        check("WRONGTYPE", true, run(ex, "GET", "l").startsWith("-WRONGTYPE"));

        run(ex, "SET", "n", "v");
        check("TTL none", ":-1\r\n", run(ex, "TTL", "n"));
        check("TTL missing", ":-2\r\n", run(ex, "TTL", "ghost"));
        run(ex, "SET", "t", "v", "EX", "1");
        check("TTL set", ":1\r\n", run(ex, "TTL", "t"));
        Thread.sleep(1200);
        check("expired GET", "$-1\r\n", run(ex, "GET", "t"));
        check("expired TTL", ":-2\r\n", run(ex, "TTL", "t"));

        // concurrency: 20 threads x 1000 INCR must give exactly 20000
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Thread t = new Thread(() -> { for (int j = 0; j < 1000; j++) run(ex, "INCR", "counter"); });
            threads.add(t);
            t.start();
        }
        for (Thread t : threads) t.join();
        check("concurrent INCR", "$5\r\n20000\r\n", run(ex, "GET", "counter"));

        // persistence: write, "restart", read back
        Path file = Files.createTempFile("test", ".aof");
        Files.delete(file);
        AppendOnlyFile aof1 = new AppendOnlyFile(file.toString());
        CommandExecutor ex1 = new CommandExecutor(new DataStore(), aof1);
        aof1.load(ex1);
        aof1.open();
        run(ex1, "SET", "a", "1");
        run(ex1, "SET", "b", "2", "EX", "100");
        run(ex1, "DEL", "a");
        run(ex1, "INCR", "b");
        run(ex1, "RPUSH", "list", "x", "y");
        aof1.close();

        AppendOnlyFile aof2 = new AppendOnlyFile(file.toString());
        CommandExecutor ex2 = new CommandExecutor(new DataStore(), aof2);
        aof2.load(ex2);
        check("AOF: deleted key gone", "$-1\r\n", run(ex2, "GET", "a"));
        check("AOF: value restored", "$1\r\n3\r\n", run(ex2, "GET", "b"));
        check("AOF: TTL restored", true, Long.parseLong(run(ex2, "TTL", "b").substring(1).trim()) > 90);
        check("AOF: list restored", ":2\r\n", run(ex2, "LLEN", "list"));
        Files.deleteIfExists(file);

        System.out.println("\n" + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
