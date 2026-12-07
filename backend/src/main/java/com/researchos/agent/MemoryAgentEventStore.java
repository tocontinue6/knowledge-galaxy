package com.researchos.agent;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存事件存储：单实例使用，也是 Redis 不可用时的降级实现。
 * 每个 run 最多保留 maxEvents 条事件，超出后丢弃最早事件。
 */
public class MemoryAgentEventStore implements AgentEventStore {

    private final int maxEvents;
    private final Map<Long, List<StoredEvent>> buffers = new ConcurrentHashMap<>();
    private final Map<Long, AtomicLong> sequences = new ConcurrentHashMap<>();
    private final Map<Long, Boolean> finished = new ConcurrentHashMap<>();

    public MemoryAgentEventStore() {
        this(2000);
    }

    public MemoryAgentEventStore(int maxEvents) {
        this.maxEvents = Math.max(maxEvents, 100);
    }

    @Override
    public synchronized String append(Long runId, String event, String data) {
        long sequence = sequences.computeIfAbsent(runId, key -> new AtomicLong()).incrementAndGet();
        String id = "m-" + sequence;
        List<StoredEvent> buffer = buffers.computeIfAbsent(runId, key -> new ArrayList<>());
        buffer.add(new StoredEvent(id, event, data));
        if (buffer.size() > maxEvents) {
            buffer.remove(0);
        }
        return id;
    }

    @Override
    public synchronized List<StoredEvent> readAfter(Long runId, String afterId, int limit) {
        List<StoredEvent> buffer = buffers.getOrDefault(runId, List.of());
        int start = 0;
        if (StringUtils.hasText(afterId)) {
            for (int i = 0; i < buffer.size(); i++) {
                if (afterId.equals(buffer.get(i).id())) {
                    start = i + 1;
                    break;
                }
            }
        }
        int end = Math.min(start + Math.max(limit, 1), buffer.size());
        return start >= buffer.size() ? List.of() : List.copyOf(buffer.subList(start, end));
    }

    @Override
    public boolean isFinished(Long runId) {
        return Boolean.TRUE.equals(finished.get(runId));
    }

    @Override
    public void finish(Long runId) {
        finished.put(runId, true);
    }
}
