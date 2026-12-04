# Redis Server in Java

A Redis-compatible, in-memory key-value server built from scratch in Java. It speaks the real **RESP protocol**, so the official `redis-cli` can connect to it, and it supports concurrent clients, key expiry and disk persistence.

**Highlights**

- Multithreaded server (thread pool) handling many clients at once
- Thread-safe storage using `ConcurrentHashMap`
- RESP protocol support, plus plain-text commands for `nc`/`telnet`
- Key expiry (TTL) with lazy deletion and a background cleanup thread
- Append-only-file (AOF) persistence with replay on restart
- 27 unit tests, including a 20-thread concurrency test
- Benchmarked at **~55,000 ops/sec** with 50 concurrent clients (localhost, persistence on)

---

## Supported commands

| Category | Commands |
|---|---|
| Basic | `PING`, `ECHO`, `SET`, `GET`, `DEL`, `EXISTS`, `KEYS`, `DBSIZE`, `FLUSHALL`, `QUIT` |
| Expiry | `SET key value EX seconds`, `SET key value PX millis`, `EXPIRE`, `PEXPIREAT`, `TTL`, `PERSIST` |
| Counters | `INCR`, `DECR` |
| Lists | `LPUSH`, `RPUSH`, `LRANGE`, `LLEN` |

Wrong-type operations return a proper `WRONGTYPE` error, as in real Redis.

---

## Getting started

**Requirements:** JDK 17 or newer.

```bash
# compile
javac -d out src/*.java test/*.java

# run the server (port 6379, data saved to appendonly.aof)
java -cp out Main

# or choose a port and data file
java -cp out Main 6380 mydata.aof
```

On Windows PowerShell, if the `*.java` wildcard fails, compile with:

```powershell
javac -d out (Get-ChildItem -Recurse -Filter *.java src,test).FullName
```

### Connect to it

```bash
redis-cli -p 6379      # the real Redis client works
nc localhost 6379      # or plain text over netcat / telnet
```

Example session:

```
> SET name Vivek
OK
> GET name
"Vivek"
> SET session abc EX 10
OK
> TTL session
(integer) 10
> INCR visits
(integer) 1
> RPUSH fruits apple mango
(integer) 2
> LRANGE fruits 0 -1
1) "apple"
2) "mango"
```

---

## Architecture

```
 Client (redis-cli / nc)
        |
        v
 +--------------+      accept()       +------------------+
 | RedisServer  | ------------------> |  Thread pool     |
 | ServerSocket |                     |  (50 threads)    |
 +--------------+                     +--------+---------+
        |                                      |
        | starts                               v
        v                              +---------------+
 +----------------+                    | ClientHandler |  one per connection
 | Expiry cleaner |                    +-------+-------+
 | (daemon thread)|                            |
 +-------+--------+                            v
         |                             +---------------+
         |                             |  RespParser   |  bytes -> command
         |                             +-------+-------+
         |                                     v
         |                             +-----------------+      +----------------+
         |                             | CommandExecutor | ---> | AppendOnlyFile |
         |                             +-------+---------+      |  (persistence) |
         |                                     v                +----------------+
         |                             +---------------+
         +---------------------------> |   DataStore   |  ConcurrentHashMap
                                       +---------------+
```

| Class | Responsibility |
|---|---|
| `Main` | Reads the port and data file, starts the server |
| `RedisServer` | Accepts connections, owns the thread pool and expiry cleaner |
| `ClientHandler` | Serves one client connection |
| `RespParser` | Parses RESP arrays and plain inline commands |
| `RespWriter` | Builds RESP replies (simple strings, integers, bulk strings, arrays, errors) |
| `CommandExecutor` | Runs each command and returns the reply |
| `DataStore` | Thread-safe storage for strings and lists, with expiry times |
| `AppendOnlyFile` | Logs write commands to disk and replays them on startup |

---

## How it works

**Concurrency.** Each client connection runs on a thread from a fixed pool of 50. All threads share one `DataStore` built on `ConcurrentHashMap`. Operations that must be atomic, such as `INCR`, use `compute()`, so concurrent increments are never lost.

**Key expiry.** Expiry times are stored as absolute timestamps. Expired keys are removed in two ways: *lazily* when a key is accessed, and *actively* by a background thread that sweeps every second.

**Persistence.** Every successful write command is appended to the AOF file in RESP format. On startup the file is replayed to rebuild the data. Relative expiry (`EX 10`) is stored as an absolute timestamp (`PXAT`), so TTLs stay correct after a restart. If the server crashed halfway through writing a command, the incomplete tail is detected and truncated on load.

---

## Tests and benchmark

```bash
# unit tests (no server needed)
java -cp out Tests

# benchmark (start the server first): <clients> <requests per client>
java -cp out Benchmark 50 2000
```

The tests cover every command, expiry timing, wrong-type errors, a 20-thread concurrent `INCR` test (must total exactly 20,000), and persistence across a simulated restart.

Sample benchmark result on a laptop, 50 clients, localhost:

```
50 clients, 200000 operations in 3.64 s -> 54,904 ops/sec
```

---

## Known limitations and future work

- The AOF file grows forever. A background **AOF rewrite/compaction** would fix this.
- The pool serves 50 clients at a time. An **NIO / event-loop** design would scale to many more connections.
- Writes are flushed to the OS but not `fsync`ed on every command.
- Not yet implemented: pub/sub, transactions, sets and hashes, authentication.

---

## Project structure

```
redis-clone/
├── src/
│   ├── Main.java
│   ├── RedisServer.java
│   ├── ClientHandler.java
│   ├── RespParser.java
│   ├── RespWriter.java
│   ├── CommandExecutor.java
│   ├── DataStore.java
│   └── AppendOnlyFile.java
├── test/
│   ├── Tests.java
│   └── Benchmark.java
└── README.md
```
