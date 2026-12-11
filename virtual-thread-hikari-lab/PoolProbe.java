import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Minimal, self-contained probe of connection-pool behaviour under a bounded
 * burst of blocking JDBC work. No Spring, no network, no real database:
 * HikariCP 5.0.1 over an in-memory H2 1.4.200 database.
 *
 * Two execution arms do exactly the same unit of work (borrow a connection,
 * run SELECT 1, hold the connection for holdMs while "working", return it):
 *   - platform : a fixed thread pool of N platform threads
 *   - virtual  : one virtual thread per task (newVirtualThreadPerTaskExecutor)
 *
 * The burst size is larger than the pool. The question is what getConnection()
 * does when more tasks than pool slots ask at once: do they queue and recover,
 * or do they hit connectionTimeout and throw?
 */
public class PoolProbe {

    static final String JDBC = "jdbc:h2:mem:probe;DB_CLOSE_DELAY=-1";

    public static void main(String[] args) throws Exception {
        if (args.length < 6) {
            System.out.println("usage: PoolProbe <arm> <poolSize> <tasks> <holdMs> <connTimeoutMs> <platformThreads>");
            System.out.println("  arm = platform | virtual");
            System.exit(2);
        }

        String arm = args[0];
        int poolSize = Integer.parseInt(args[1]);
        int tasks = Integer.parseInt(args[2]);
        long holdMs = Long.parseLong(args[3]);
        long connTimeoutMs = Long.parseLong(args[4]);
        int platformThreads = Integer.parseInt(args[5]);

        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(JDBC);
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setMaximumPoolSize(poolSize);
        cfg.setMinimumIdle(poolSize);
        cfg.setConnectionTimeout(connTimeoutMs);
        cfg.setPoolName("probe-" + arm);
        cfg.setLeakDetectionThreshold(0);

        HikariDataSource ds = new HikariDataSource(cfg);

        ExecutorService exec = arm.equals("virtual")
                ? Executors.newVirtualThreadPerTaskExecutor()
                : Executors.newFixedThreadPool(platformThreads);

        AtomicInteger ok = new AtomicInteger();
        AtomicInteger timeouts = new AtomicInteger();
        AtomicInteger otherErrors = new AtomicInteger();
        AtomicLong maxActive = new AtomicLong();
        AtomicLong maxPending = new AtomicLong();
        AtomicLong totalConnectionWaitMs = new AtomicLong();

        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(tasks);

        // warm the pool so first-task connection creation is not part of the burst
        try (Connection c = ds.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT 1")) {
            rs.next();
        }

        long t0 = System.nanoTime();
        for (int i = 0; i < tasks; i++) {
            exec.submit(() -> {
                try {
                    start.await();
                    long borrowStart = System.nanoTime();
                    try (Connection c = ds.getConnection()) {
                        long waitedMs = (System.nanoTime() - borrowStart) / 1_000_000L;
                        totalConnectionWaitMs.addAndGet(waitedMs);
                        maxActive.accumulateAndGet(ds.getHikariPoolMXBean().getActiveConnections(), Math::max);
                        maxPending.accumulateAndGet(ds.getHikariPoolMXBean().getThreadsAwaitingConnection(), Math::max);
                        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT 1")) {
                            rs.next();
                        }
                        // Simulate downstream work while the connection is checked out.
                        // This is the anti-pattern that turns a thread-count problem into
                        // a connection-count problem. Both arms do it identically.
                        Thread.sleep(holdMs);
                    }
                    ok.incrementAndGet();
                } catch (SQLException e) {
                    String m = e.getMessage() == null ? "" : e.getMessage();
                    if (m.contains("Connection is not available")) {
                        timeouts.incrementAndGet();
                    } else {
                        otherErrors.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    otherErrors.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        System.out.println("arm=" + arm
                + " pool=" + poolSize
                + " tasks=" + tasks
                + " holdMs=" + holdMs
                + " connTimeoutMs=" + connTimeoutMs
                + " platformThreads=" + platformThreads);
        System.out.println("ok=" + ok.get()
                + " timeouts=" + timeouts.get()
                + " otherErrors=" + otherErrors.get()
                + " elapsedMs=" + elapsedMs
                + " maxActive=" + maxActive.get()
                + " maxPending=" + maxPending.get()
                + " totalConnWaitMs=" + totalConnectionWaitMs.get()
                + " threadsVirtual=" + (arm.equals("virtual")));

        exec.shutdownNow();
        ds.close();
    }
}
