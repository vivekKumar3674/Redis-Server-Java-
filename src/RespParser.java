import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Reads one command from a stream.
 * Supports real RESP (what redis-cli sends) and plain inline text (nc / telnet).
 * Returns null at end of stream, an empty list for a blank line.
 */
public class RespParser {
    private static final int MAX_ARGS = 1_000_000;
    private static final int MAX_BULK = 64 * 1024 * 1024;

    public static List<String> readCommand(InputStream in) throws IOException {
        int first = in.read();
        if (first == -1) return null;

        if (first == '*') {                                   // RESP array
            int count = parseInt(readLine(in, in.read()));
            if (count < 0 || count > MAX_ARGS) throw new IOException("Protocol error: bad array length");
            List<String> args = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                if (in.read() != '$') throw new IOException("Protocol error: expected '$'");
                int len = parseInt(readLine(in, in.read()));
                if (len < 0 || len > MAX_BULK) throw new IOException("Protocol error: bad bulk length");
                byte[] buf = new byte[len];
                int off = 0;
                while (off < len) {
                    int n = in.read(buf, off, len - off);
                    if (n < 0) throw new EOFException();
                    off += n;
                }
                if (in.read() != '\r' || in.read() != '\n') throw new IOException("Protocol error: missing CRLF");
                args.add(new String(buf, StandardCharsets.UTF_8));
            }
            return args;
        }

        String line = readLine(in, first).trim();             // inline command
        if (line.isEmpty()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(line.split("\\s+")));
    }

    private static String readLine(InputStream in, int b) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (b != '\n') {
            if (b == -1) throw new EOFException();
            buf.write(b);
            b = in.read();
        }
        String s = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    private static int parseInt(String s) throws IOException {
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { throw new IOException("Protocol error: invalid number"); }
    }
}
