import java.nio.charset.StandardCharsets;
import java.util.List;

/** Builds RESP (Redis wire protocol) replies. */
public class RespWriter {
    public static String simple(String s)  { return "+" + s + "\r\n"; }
    public static String error(String s)   { return "-" + s + "\r\n"; }
    public static String integer(long n)   { return ":" + n + "\r\n"; }

    public static String bulk(String s) {
        if (s == null) return "$-1\r\n";
        return "$" + s.getBytes(StandardCharsets.UTF_8).length + "\r\n" + s + "\r\n";
    }

    /** Array of bulk strings. Also used to write commands to the AOF file. */
    public static String array(List<String> items) {
        StringBuilder sb = new StringBuilder("*").append(items.size()).append("\r\n");
        for (String item : items) sb.append(bulk(item));
        return sb.toString();
    }
}
