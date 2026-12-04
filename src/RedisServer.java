import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.*;

/** Accepts connections, owns the thread pool, the data store and the expiry cleaner. */
public class RedisServer {
    private final int port;
    private final ExecutorService pool = Executors.newFixedThreadPool(50);
    private final DataStore store = new DataStore();
    private final CommandExecutor executor;

    public RedisServer(int port, String aofPath) throws IOException {
        this.port = port;
        AppendOnlyFile aof = aofPath == null ? null : new AppendOnlyFile(aofPath);
        this.executor = new CommandExecutor(store, aof);
        if (aof != null) {
            aof.load(executor);      // rebuild data from disk
            aof.open();              // then start appending
        }
    }

    public void start() throws IOException {
        ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "expiry-cleaner");
            t.setDaemon(true);
            return t;
        });
        cleaner.scheduleAtFixedRate(store::purgeExpired, 1, 1, TimeUnit.SECONDS);

        try (ServerSocket server = new ServerSocket(port)) {
            System.out.println("Server listening on port " + port);
            while (true) {
                Socket client = server.accept();
                pool.execute(new ClientHandler(client, executor));
            }
        } finally {
            pool.shutdown();
            cleaner.shutdown();
        }
    }
}
