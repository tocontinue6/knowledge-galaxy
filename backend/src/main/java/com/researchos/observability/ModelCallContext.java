package com.researchos.observability;

/**
 * 模型调用上下文：由业务入口写入，供 {@link InstrumentedModelClient} 埋点使用。
 * 只在当前线程生效；入口必须用 try/finally 调用 clear，避免线程池复用导致串号。
 */
public final class ModelCallContext {

    private static final ThreadLocal<State> HOLDER = new ThreadLocal<>();

    private ModelCallContext() {
    }

    public static void open(Long userId, Long runId, Long taskId, String action) {
        HOLDER.set(new State(userId, runId, taskId, action == null ? "UNKNOWN" : action.trim()));
    }

    public static State current() {
        return HOLDER.get();
    }

    /** 记录一次内部重试，由真实客户端在重试前调用 */
    public static void markRetry() {
        State state = HOLDER.get();
        if (state != null) {
            state.retries++;
        }
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 上下文快照：重试次数在同一业务调用内累计 */
    public static final class State {
        private final Long userId;
        private final Long runId;
        private final Long taskId;
        private final String action;
        private int retries;

        private State(Long userId, Long runId, Long taskId, String action) {
            this.userId = userId;
            this.runId = runId;
            this.taskId = taskId;
            this.action = action;
        }

        public Long userId() {
            return userId;
        }

        public Long runId() {
            return runId;
        }

        public Long taskId() {
            return taskId;
        }

        public String action() {
            return action;
        }

        public int retries() {
            return retries;
        }
    }
}
