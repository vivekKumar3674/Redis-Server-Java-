import java.io.*;
import java.net.Socket;
import java.util.*;

/** Usage: java -cp out Benchmark [clients] [requestsPerClient] [port] */
public class Benchmark {
    public static void main(String[] args) throws Exception {
        int clients = args.length > 0 ? Integer.parseInt(args[0]) : 50;
        int perClient = args.length > 1 ? Integer.parseInt(args[1]) : 2000;
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 6379;

        Thread[] threads = new Thread[clients];
        long start = System.nanoTime();
        for (int c = 0; c < clients; c++) {
            final int id = c;
            threads[c] = new Thread(() -> {
                try (Socket s = new Socket("localhost", port)) {
                    OutputStream out = new BufferedOutputStream(s.getOutputStream());
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
                    for (int i = 0; i < perClient; i++) {
                        String key = "key:" + id + ":" + i;
                        send(out, "SET", key, "value" + i);
                        in.readLine();                           // +OK
                        send(out, "GET", key);
                        in.readLine();                           // $len
                        in.readLine();                           // value
                    }
                } catch (IOException e) {
                    System.out.println("Client " + id + " failed: " + e);
                }
            });
            threads[c].start();
        }
        for (Thread t : threads) t.join();

        double seconds = (System.nanoTime() - start) / 1e9;
        long ops = (long) clients * perClient * 2;               // SET + GET per iteration
        System.out.printf("%d clients, %d operations in %.2f s -> %,.0f ops/sec%n",
                clients, ops, seconds, ops / seconds);
    }

    private static void send(OutputStream out, String... parts) throws IOException {
        out.write(RespWriter.array(Arrays.asList(parts)).getBytes("UTF-8"));
        out.flush();
    }
}
