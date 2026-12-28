package com.researchos.agent.evidence;

/** 证据充分性状态：SUFFICIENT 正常回答；PARTIAL 允许回答已支持部分并说明缺口；INSUFFICIENT 不生成无依据事实结论。 */
public enum EvidenceStatus {
    SUFFICIENT,
    PARTIAL,
    INSUFFICIENT
}
