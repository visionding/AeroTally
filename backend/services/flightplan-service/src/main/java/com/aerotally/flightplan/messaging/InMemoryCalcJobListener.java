package com.aerotally.flightplan.messaging;

import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import com.aerotally.flightplan.outbox.OutboxService;
import com.aerotally.flightplan.service.CalcJobWorker;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local-profile consumer for calc-requested events. Runs jobs on a bounded worker pool so the outbox relay
 * thread is not blocked by calculations.
 */
@Component
@Profile("memory")
public class InMemoryCalcJobListener {

    private static final Logger log = LoggerFactory.getLogger(InMemoryCalcJobListener.class);

    private final InMemoryMessagePublisher publisher;
    private final CalcJobWorker worker;
    private final ThreadPoolExecutor executor;
    private Runnable subscription;

    public InMemoryCalcJobListener(InMemoryMessagePublisher publisher,
                                   CalcJobWorker worker,
                                   @Value("${aerotally.calc-job.worker-threads:4}") int workerThreads) {
        this.publisher = publisher;
        this.worker = worker;
        int threads = Math.max(1, workerThreads);
        AtomicInteger counter = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(threads * 16),
                runnable -> {
                    Thread thread = new Thread(runnable, "calc-worker-" + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    @PostConstruct
    void subscribe() {
        subscription = publisher.subscribe(OutboxService.TOPIC_CALC_REQUESTED, this::onMessage);
    }

    @PreDestroy
    void shutdown() {
        if (subscription != null) {
            subscription.run();
        }
        executor.shutdown();
    }

    void onMessage(PublishedMessage message) {
        Object payload = message.payload();
        if (!(payload instanceof String text)) {
            log.warn("Ignoring non-text calc-requested payload eventId={}", message.eventId());
            return;
        }
        executor.execute(() -> {
            try {
                worker.handleMessage(text);
            } catch (RuntimeException ex) {
                log.warn("Calc worker failed eventId={}: {}", message.eventId(), ex.getClass().getSimpleName());
            }
        });
    }
}
