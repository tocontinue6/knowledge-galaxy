package com.researchos.agent;

import java.util.List;

/**
 * Agent 事件存储边界：单实例内存实现用于本地/降级，Redis Stream 实现支持多实例订阅与断线重放。
 * 事件 id 由存储生成且单调递增，供订阅端记录消费位点。
 */
public interface AgentEventStore {

    String append(Long runId, String event, String data);

    /**
     * @param afterId 只返回该 id 之后的事件，null 表示从头读取
     */
    List<StoredEvent> readAfter(Long runId, String afterId, int limit);

    boolean isFinished(Long runId);

    void finish(Long runId);

    record StoredEvent(String id, String event, String data) {
    }
}
