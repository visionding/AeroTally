package com.aerotally.common.core.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Process-local pub/sub and bounded history for local runs and tests. Messages are lost on restart and are not
 * visible to other service processes.
 */
public class InMemoryMessagePublisher implements MessagePublisher {

    private static final Logger log = LoggerFactory.getLogger(InMemoryMessagePublisher.class);
    private static final int MAX_HISTORY = 512;

    private final Map<String, CopyOnWriteArrayList<Consumer<PublishedMessage>>> subscribers =
            new ConcurrentHashMap<>();
    private final Deque<PublishedMessage> history = new ArrayDeque<>();

    @Override
    public void publish(PublishedMessage message) {
        synchronized (history) {
            history.addLast(message);
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }
        List<Consumer<PublishedMessage>> listeners = subscribers.get(message.topic());
        if (listeners == null) {
            return;
        }
        for (Consumer<PublishedMessage> listener : listeners) {
            try {
                listener.accept(message);
            } catch (RuntimeException ex) {
                log.warn("In-memory subscriber failed for topic {}: {}", message.topic(), ex.getMessage());
            }
        }
    }

    /**
     * Registers a subscriber for one topic and returns a handle that removes it.
     */
    public Runnable subscribe(String topic, Consumer<PublishedMessage> listener) {
        CopyOnWriteArrayList<Consumer<PublishedMessage>> listeners =
                subscribers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>());
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public List<PublishedMessage> published(String topic) {
        synchronized (history) {
            List<PublishedMessage> result = new ArrayList<>();
            for (PublishedMessage message : history) {
                if (message.topic().equals(topic)) {
                    result.add(message);
                }
            }
            return List.copyOf(result);
        }
    }

    public void clear() {
        synchronized (history) {
            history.clear();
        }
    }
}
