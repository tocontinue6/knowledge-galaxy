package com.researchos.graph.projection;

/**
 * 关系投影时端点节点不存在或未激活，事件转入重试。
 */
public class EndpointMissingException extends RuntimeException {

    public EndpointMissingException(String message) {
        super(message);
    }
}
