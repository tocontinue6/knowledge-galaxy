package com.researchos.agent;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内存事件存储单元测试：事件顺序、位点读取、容量裁剪与结束标记。
 * 该实现同时是 Redis 不可用时的降级路径，行为必须与 Stream 实现保持一致。
 */
class MemoryAgentEventStoreTest {

    @Test
    void appendAndReadAfterShouldFollowInsertOrder() {
        MemoryAgentEventStore store = new MemoryAgentEventStore(10);
        String first = store.append(1L, "agent_status", "{\"stage\":\"RERANKING\"}");
        String second = store.append(1L, "chunk", "{\"text\":\"a\"}");

        List<AgentEventStore.StoredEvent> all = store.readAfter(1L, null, 10);
        assertThat(all).hasSize(2);
        assertThat(all.get(0).id()).isEqualTo(first);
        assertThat(all.get(1).id()).isEqualTo(second);

        List<AgentEventStore.StoredEvent> tail = store.readAfter(1L, first, 10);
        assertThat(tail).hasSize(1);
        assertThat(tail.get(0).event()).isEqualTo("chunk");
    }

    @Test
    void readAfterShouldRespectLimit() {
        MemoryAgentEventStore store = new MemoryAgentEventStore(10);
        for (int i = 0; i < 5; i++) {
            store.append(2L, "chunk", "{}");
        }

        assertThat(store.readAfter(2L, null, 2)).hasSize(2);
        assertThat(store.readAfter(2L, null, 100)).hasSize(5);
        assertThat(store.readAfter(99L, null, 10)).isEmpty();
    }

    @Test
    void bufferShouldKeepLatestEventsWhenOverLimit() {
        // 容量下限为 100，超出部分淘汰最早事件
        MemoryAgentEventStore store = new MemoryAgentEventStore(100);
        for (int i = 0; i < 105; i++) {
            store.append(3L, "chunk", "{\"index\":" + i + "}");
        }

        List<AgentEventStore.StoredEvent> events = store.readAfter(3L, null, 200);
        assertThat(events).hasSize(100);
        assertThat(events.get(99).data()).isEqualTo("{\"index\":104}");
    }

    @Test
    void finishShouldMarkRunCompleted() {
        MemoryAgentEventStore store = new MemoryAgentEventStore(10);
        assertThat(store.isFinished(4L)).isFalse();

        store.finish(4L);

        assertThat(store.isFinished(4L)).isTrue();
    }
}
