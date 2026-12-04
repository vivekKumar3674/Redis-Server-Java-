public class Main {
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 6379;
        String aofPath = args.length > 1 ? args[1] : "appendonly.aof";
        new RedisServer(port, aofPath).start();
    }
}
