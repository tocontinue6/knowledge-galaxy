package com.researchos.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Redis Stream 事件存储：事件按 run 写入独立 Stream（近似修剪到 2000 条，24 小时过期），
 * 支持多实例订阅与断线重放；Redis 异常时整体降级到内存实现，保证生成过程不被阻断。
 */
public class RedisAgentEventStore implements AgentEventStore {

    private static final Logger log = LoggerFactory.getLogger(RedisAgentEventStore.class);
    private static final String EVENT_KEY_PREFIX = "agent:events:";
    private static final String FINISHED_KEY_PREFIX = "agent:finished:";
    private static final Duration TTL = Duration.ofHours(24);
    private static final long MAX_EVENTS = 2000L;

    private final StringRedisTemplate redis;
    private final AgentEventStore fallback;
    private final AtomicBoolean degraded = new AtomicBoolean(false);

    public RedisAgentEventStore(StringRedisTemplate redis, AgentEventStore fallback) {
        this.redis = redis;
        this.fallback = fallback;
    }

    @Override
    public String append(Long runId, String event, String data) {
        if (degraded.get()) {
            return fallback.append(runId, event, data);
        }
        try {
            String key = eventKey(runId);
            RecordId recordId = redis.opsForStream().add(key, Map.of("event", event, "data", data));
            redis.opsForStream().trim(key, MAX_EVENTS);
            redis.expire(key, TTL);
            if (recordId == null) {
                return fallback.append(runId, event, data);
            }
            return recordId.getValue();
        } catch (RuntimeException ex) {
            degrade(ex);
            return fallback.append(runId, event, data);
        }
    }

    @Override
    public List<StoredEvent> readAfter(Long runId, String afterId, int limit) {
        if (degraded.get()) {
            return fallback.readAfter(runId, afterId, limit);
        }
        try {
            Range<String> range = afterId == null
                    ? Range.unbounded()
                    : Range.of(Range.Bound.exclusive(afterId), Range.Bound.unbounded());
            List<MapRecord<String, Object, Object>> records = redis.opsForStream()
                    .range(eventKey(runId), range, Limit.limit().count(Math.max(limit, 1)));
            List<StoredEvent> events = new ArrayList<>(records.size());
            for (MapRecord<String, Object, Object> record : records) {
                Map<Object, Object> value = record.getValue();
                events.add(new StoredEvent(record.getId().getValue(),
                        stringValue(value.get("event")), stringValue(value.get("data"))));
            }
            return events;
        } catch (RuntimeException ex) {
            degrade(ex);
            return fallback.readAfter(runId, afterId, limit);
        }
    }

    @Override
    public boolean isFinished(Long runId) {
        if (degraded.get()) {
            return fallback.isFinished(runId);
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(finishedKey(runId)));
        } catch (RuntimeException ex) {
            degrade(ex);
            return fallback.isFinished(runId);
        }
    }

    @Override
    public void finish(Long runId) {
        if (degraded.get()) {
            fallback.finish(runId);
            return;
        }
        try {
            redis.opsForValue().set(finishedKey(runId), "1", TTL);
            redis.expire(eventKey(runId), TTL);
        } catch (RuntimeException ex) {
            degrade(ex);
            fallback.finish(runId);
        }
    }

    private String eventKey(Long runId) {
        return EVENT_KEY_PREFIX + runId;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String finishedKey(Long runId) {
        return FINISHED_KEY_PREFIX + runId;
    }

    private void degrade(RuntimeException ex) {
        if (degraded.compareAndSet(false, true)) {
            log.warn("Agent 事件流降级为内存实现 cause={}", ex.getMessage());
        }
    }
}
