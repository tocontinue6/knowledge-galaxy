package com.researchos.agent.task;

import com.researchos.model.ModelClient;

/** 任务分类运行环境：模型客户端由 EffectiveModelResolver 快照提供，离线时不得发起模型调用。 */
public record TaskClassificationContext(ModelClient client, boolean offline) {
}
