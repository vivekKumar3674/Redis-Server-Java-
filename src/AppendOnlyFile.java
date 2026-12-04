import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

/**
 * Persistence: every write command is appended to a file in RESP format.
 * On startup the file is replayed to rebuild the data.
 */
public class AppendOnlyFile {
    private final Path path;
    private OutputStream out;

    public AppendOnlyFile(String file) { this.path = Paths.get(file); }

    /** Replays the file through the executor (with logging off). */
    public void load(CommandExecutor executor) throws IOException {
        if (!Files.exists(path)) return;
        long good = 0;
        int count = 0;
        try (CountingInputStream in = new CountingInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            while (true) {
                List<String> cmd;
                try {
                    cmd = RespParser.readCommand(in);
                } catch (IOException e) {
                    System.out.println("AOF: ignoring incomplete tail of file");
                    break;
                }
                if (cmd == null) break;
                if (!cmd.isEmpty()) { executor.execute(cmd, true); count++; }
                good = in.count;
            }
        }
        if (good < Files.size(path)) {                       // cut off a half-written last command
            try (FileChannel ch = FileChannel.open(path, StandardOpenOption.WRITE)) { ch.truncate(good); }
        }
        System.out.println("AOF: replayed " + count + " commands");
    }

    public void open() throws IOException {
        out = new BufferedOutputStream(Files.newOutputStream(path, StandardOpenOption.CREATE, StandardOpenOption.APPEND));
    }

    public synchronized void append(List<String> command) {
        try {
            out.write(RespWriter.array(command).getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException e) {
            System.out.println("AOF write failed: " + e.getMessage());
        }
    }

    public synchronized void close() {
        try { if (out != null) out.close(); } catch (IOException ignored) { }
    }

    private static class CountingInputStream extends FilterInputStream {
        long count = 0;
        CountingInputStream(InputStream in) { super(in); }
        @Override public int read() throws IOException {
            int b = super.read();
            if (b >= 0) count++;
            return b;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
    }
}
