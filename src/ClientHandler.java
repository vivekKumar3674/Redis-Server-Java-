import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Serves one client connection on a thread-pool thread. */
public class ClientHandler implements Runnable {
    private final Socket socket;
    private final CommandExecutor executor;

    public ClientHandler(Socket socket, CommandExecutor executor) {
        this.socket = socket;
        this.executor = executor;
    }

    @Override
    public void run() {
        try (Socket s = socket;
             InputStream in = new BufferedInputStream(s.getInputStream());
             OutputStream out = new BufferedOutputStream(s.getOutputStream())) {
            while (true) {
                List<String> cmd;
                try {
                    cmd = RespParser.readCommand(in);
                } catch (EOFException e) {
                    break;                                       // client disconnected
                } catch (IOException e) {
                    write(out, RespWriter.error("ERR " + e.getMessage()));
                    break;
                }
                if (cmd == null) break;
                if (cmd.isEmpty()) continue;
                if (cmd.get(0).equalsIgnoreCase("QUIT")) {
                    write(out, RespWriter.simple("OK"));
                    break;
                }
                write(out, executor.execute(cmd, false));
            }
        } catch (IOException e) {
            // connection reset etc. - nothing to do
        }
    }

    private void write(OutputStream out, String reply) throws IOException {
        out.write(reply.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
