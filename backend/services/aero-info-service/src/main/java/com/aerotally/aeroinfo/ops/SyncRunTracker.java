package com.aerotally.aeroinfo.ops;

import com.aerotally.aeroinfo.generated.model.OpsSyncRun;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Bounded in-memory ledger of provider pulls for the monitor BFF. Providers are request-driven
 * in the current architecture, so each pull is one run; history resets on process restart.
 */
@Component
public class SyncRunTracker {

    private static final int MAX_RUNS = 100;

    private final Deque<OpsSyncRun> runs = new ArrayDeque<>();
    private final AtomicLong sequence = new AtomicLong();
    private final Map<String, Instant> lastSuccessAt = new ConcurrentHashMap<>();

    public <T> T track(String dataset, String provider, Supplier<T> call, ToIntFunction<T> fetchedCount) {
        Instant startedAt = Instant.now();
        long startedNanos = System.nanoTime();
        try {
            T result = call.get();
            record(dataset, provider, "SUCCESS", startedAt, elapsedMs(startedNanos), fetchedCount.applyAsInt(result), 0);
            return result;
        } catch (RuntimeException ex) {
            record(dataset, provider, "FAILED", startedAt, elapsedMs(startedNanos), 0, 1);
            throw ex;
        }
    }

    public void recordSuccess(String dataset, String provider, Instant startedAt, long durationMs, int fetched) {
        record(dataset, provider, "SUCCESS", startedAt, durationMs, fetched, 0);
    }

    public void recordFailure(String dataset, String provider, Instant startedAt, long durationMs, int failed) {
        record(dataset, provider, "FAILED", startedAt, durationMs, 0, failed);
    }

    public synchronized List<OpsSyncRun> recent(int limit) {
        int size = Math.min(limit, runs.size());
        return new ArrayList<>(runs).subList(0, size);
    }

    private synchronized void record(String dataset, String provider, String status, Instant startedAt,
                                     long durationMs, int fetched, int failed) {
        Instant finishedAt = Instant.now();
        if ("SUCCESS".equals(status)) {
            lastSuccessAt.put(dataset, finishedAt);
        }
        OpsSyncRun run = new OpsSyncRun()
                .id("sr_" + sequence.incrementAndGet())
                .dataset(OpsSyncRun.DatasetEnum.fromValue(dataset))
                .provider(provider == null ? "UNKNOWN" : provider)
                .status(OpsSyncRun.StatusEnum.fromValue(status))
                .startedAt(toOffset(startedAt))
                .finishedAt(toOffset(finishedAt))
                .durationMs((int) Math.min(durationMs, Integer.MAX_VALUE))
                .fetched(fetched)
                .upserted(0)
                .failed(failed);
        Instant last = lastSuccessAt.get(dataset);
        if (last != null) {
            run.lastSuccessAt(toOffset(last));
        }
        runs.addFirst(run);
        while (runs.size() > MAX_RUNS) {
            runs.removeLast();
        }
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
