package com.researchos.agent;

import com.researchos.common.util.JsonUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Agent 事件总线：事件统一写入 AgentEventStore（默认 Redis Stream）。
 * 发布方在本实例直接推送在线连接，其余实例或断线重连的客户端由定时轮询从存储补齐，
 * 因此同一 run 的订阅不再依赖进程内状态，可跨实例部署。
 */
@Component
public class AgentEventPublisher {

    private static final long EMITTER_TIMEOUT_MS = 10 * 60 * 1000L;
    private static final long POLL_INTERVAL_MS = 300L;
    private static final int POLL_BATCH = 200;
    private static final int MAX_REPLAY = 2000;

    private final AgentEventStore store;
    private final Map<Long, CopyOnWriteArrayList<Subscriber>> subscribers =
            new ConcurrentHashMap<>();
    private final ScheduledExecutorService poller;

    public AgentEventPublisher(AgentEventStore store) {
        this.store = store;
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "agent-event-poller");
            thread.setDaemon(true);
            return thread;
        };
        this.poller = Executors.newSingleThreadScheduledExecutor(factory);
        this.poller.scheduleWithFixedDelay(this::poll, POLL_INTERVAL_MS, POLL_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    /**
     * 订阅：先重放历史事件，再登记在线连接；run 已结束时重放完直接关闭。
     */
    public SseEmitter subscribe(Long runId) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        Subscriber subscriber = new Subscriber(emitter);
        subscriber.deliver(store.readAfter(runId, null, MAX_REPLAY));
        if (store.isFinished(runId)) {
            emitter.complete();
            return emitter;
        }
        subscribers.computeIfAbsent(runId, key -> new CopyOnWriteArrayList<>()).add(subscriber);
        emitter.onCompletion(() -> remove(runId, subscriber));
        emitter.onTimeout(() -> remove(runId, subscriber));
        emitter.onError(error -> remove(runId, subscriber));
        return emitter;
    }

    public void publish(Long runId, String event, Object data) {
        String payload = JsonUtils.toJson(data);
        String id = store.append(runId, event, payload);
        List<Subscriber> active = subscribers.get(runId);
        if (active != null) {
            AgentEventStore.StoredEvent record = new AgentEventStore.StoredEvent(id, event, payload);
            for (Subscriber subscriber : active) {
                subscriber.deliver(List.of(record));
            }
        }
    }

    /**
     * 结束事件流：之后订阅的客户端重放历史后立即关闭。
     */
    public void finish(Long runId) {
        store.finish(runId);
        List<Subscriber> active = subscribers.remove(runId);
        if (active != null) {
            for (Subscriber subscriber : active) {
                subscriber.complete();
            }
        }
    }

    /**
     * 轮询补齐：把其他实例写入的事件与断线期间遗漏的事件推给在线连接。
     */
    private void poll() {
        try {
            for (Map.Entry<Long, CopyOnWriteArrayList<Subscriber>> entry : subscribers.entrySet()) {
                Long runId = entry.getKey();
                boolean finished = store.isFinished(runId);
                for (Subscriber subscriber : entry.getValue()) {
                    subscriber.poll(store, runId, POLL_BATCH);
                    if (finished && store.readAfter(runId, subscriber.lastId(), 1).isEmpty()) {
                        subscriber.complete();
                        entry.getValue().remove(subscriber);
                    }
                }
                if (entry.getValue().isEmpty()) {
                    subscribers.remove(runId, entry.getValue());
                }
            }
        } catch (RuntimeException ignored) {
            // 轮询异常不中断调度，下一轮继续
        }
    }

    private void remove(Long runId, Subscriber subscriber) {
        List<Subscriber> list = subscribers.get(runId);
        if (list != null) {
            list.remove(subscriber);
        }
    }

    private static final class Subscriber {

        private final SseEmitter emitter;
        private String lastId;

        private Subscriber(SseEmitter emitter) {
            this.emitter = emitter;
        }

        private synchronized void deliver(List<AgentEventStore.StoredEvent> events) {
            for (AgentEventStore.StoredEvent event : events) {
                try {
                    emitter.send(SseEmitter.event().name(event.event())
                            .data(event.data(), MediaType.TEXT_PLAIN));
                    lastId = event.id();
                } catch (Exception ignored) {
                    // 连接已断开由 onError/onCompletion 清理，继续推送给其他订阅者
                }
            }
        }

        private synchronized void poll(AgentEventStore store, Long runId, int batch) {
            deliver(store.readAfter(runId, lastId, batch));
        }

        private synchronized String lastId() {
            return lastId;
        }

        private void complete() {
            emitter.complete();
        }
    }
}
