# Virtual-thread / connection-pool probe

A minimal, self-contained experiment on what happens when more concurrent
tasks than connection-pool slots ask for a JDBC connection at the same time.

No Spring, no network, no real database: HikariCP 5.0.1 over an in-memory
H2 1.4.200 database. The only difference between the two arms is the executor:

- `platform`: `Executors.newFixedThreadPool(8)`
- `virtual`: `Executors.newVirtualThreadPerTaskExecutor()` (JDK 21+)

Every task does the same unit of work: borrow a connection, run `SELECT 1`,
hold the connection for `holdMs` while "doing work", then return it. The
connection is deliberately held across the simulated work — that is the
anti-pattern which turns a thread-count question into a connection-count
question. Both arms do it identically, so the only variable is the executor.

## Environment

- JDK: Amazon Corretto 21.0.13.1 (LTS)
- HikariCP 5.0.1, H2 1.4.200, slf4j-api 2.0.9
- macOS, local run on 2026-12-11

Dependencies are expected in the local Maven cache; no download happens at
run time.

## Run

```bash
export JAVA_HOME=/path/to/jdk-21/Contents/Home   # macOS layout
bash verify.sh
```

The script compiles `PoolProbe.java` and runs six cases. To run a single
case by hand:

```bash
JAVA="$JAVA_HOME/bin/java"
CP="<hikari>:<h2>:<slf4j-api>:<slf4j-simple>"
$JAVA -cp ".:$CP" PoolProbe virtual 8 60 800 500 8
# args: arm poolSize tasks holdMs connTimeoutMs platformThreads
```

## Recorded results

Pool size 8, burst 60 tasks. `ok` = tasks that borrowed a connection and
finished; `timeouts` = `SQLException` "Connection is not available, request
timed out"; `maxPending` = peak threads waiting for a connection.

| Arm | holdMs | connTimeoutMs | ok | timeouts | maxPending | elapsedMs |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| platform (8 threads) | 150 | 2000 | 60 | 0 | 2 | 1288 |
| virtual | 150 | 2000 | 60 | 0 | 57 | 1387 |
| platform (8 threads) | 800 | 500 | 60 | 0 | 3 | 6598 |
| virtual | 800 | 500 | **8** | **52** | 57 | 880 |
| platform (8 threads) | 800 | 2000 | 60 | 0 | 3 | — |
| virtual | 800 | 2000 | **24** | **36** | 57 | 2609 |

## What this shows and what it does not

The 8-thread platform pool is its own throttle: at most 8 tasks can hold a
connection, so the pool never sees more than a couple of waiters and every
task eventually succeeds, just slowly (6.6 s). The virtual-thread executor
has no such throttle: all 60 tasks arrive at the 8-slot pool at once, 57 queue
for a connection, and when `holdMs` exceeds `connTimeoutMs` most of them time
out. Thread abundance moved the bottleneck to the pool without changing the
pool.

This is not a benchmark and not a production incident. It is a synthetic
fixture with an in-memory database and a fixed sleep standing in for work.
It demonstrates a mechanism — unbounded concurrency plus a bounded downstream
resource — not a latency or throughput ranking of any framework or JDK. It
does not model Tomcat, `@Transactional`, HikariCP's `leakDetectionThreshold`,
OS scheduling, or a real database's connection cost.
