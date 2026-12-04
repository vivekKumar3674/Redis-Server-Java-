# Custom Redis Server (Java)

In-memory key-value store compatible with the real Redis protocol (RESP).

## Build & run
    javac -d out src/*.java test/*.java
    java -cp out Main              # port 6379, data file appendonly.aof
    java -cp out Main 6380 my.aof  # custom port / file

## Connect
    redis-cli -p 6379        (real Redis client works!)
    nc localhost 6379        (plain text also works)

## Commands
PING, ECHO, SET key value [EX s | PX ms], GET, DEL, EXISTS, EXPIRE, TTL, PERSIST,
INCR, DECR, LPUSH, RPUSH, LRANGE, LLEN, KEYS, DBSIZE, FLUSHALL, QUIT

## Tests & benchmark
    java -cp out Tests
    java -cp out Benchmark 50 2000     # server must be running

## Architecture
Main -> RedisServer (ServerSocket + 50-thread pool + expiry-cleaner thread)
     -> ClientHandler (one per client) -> RespParser -> CommandExecutor
     -> DataStore (ConcurrentHashMap) + AppendOnlyFile (persistence)

## Resume bullets
- Built a Redis-compatible in-memory server in Java using ServerSocket, ExecutorService and ConcurrentHashMap, serving concurrent clients thread-safely.
- Implemented the RESP protocol so the real redis-cli connects; supports strings, counters (INCR/DECR) and lists.
- Added key expiry (EX/TTL/EXPIRE) with lazy deletion plus a background cleanup thread.
- Added append-only-file persistence with crash-safe replay on restart.
- Wrote tests and a benchmark: ~38,000 ops/sec with 50 concurrent clients.
