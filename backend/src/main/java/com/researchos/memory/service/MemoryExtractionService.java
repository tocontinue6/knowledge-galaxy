package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.memory.mapper.MemoryCandidateMapper;
import com.researchos.memory.model.MemoryCandidate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 候选记忆提炼：一期只做规则提炼（模型提炼默认关闭），结果写入候选表，不直接写正式记忆。
 * 触发来源为对话、回答反馈与知识纠错；批注不自动提炼；一次性指令、问句、敏感信息一律排除。
 * 同一用户相同规范化内容只保留一条候选，重复触发时更新置信度与来源。
 */
@Service
public class MemoryExtractionService {

    private static final Logger log = LoggerFactory.getLogger(MemoryExtractionService.class);

    private static final int CANDIDATE_TTL_DAYS = 30;
    private static final int MIN_TEXT_LENGTH = 4;
    private static final int MAX_SOURCE_LENGTH = 500;
    private static final int MAX_CANDIDATE_LENGTH = 200;
    private static final BigDecimal DEFAULT_CONFIDENCE = new BigDecimal("0.650");

    private static final List<String> ONE_TIME_MARKERS = List.of(
            "这次", "本次", "暂时", "临时", "当前", "就这一次", "仅这次",
            "先这样", "先别", "先不", "先试试", "先暂停", "先按");
    private static final List<String> LONG_TERM_MARKERS = List.of(
            "以后", "今后", "往后", "记住", "记一下", "总是", "一律", "统一", "每次",
            "始终", "一直", "偏好", "习惯", "默认", "都先", "都要", "所有回答", "凡是");
    private static final List<String> CONTENT_PREFIXES = List.of(
            "请记住", "记住我", "记住", "请记一下", "记一下", "以后", "今后", "往后",
            "希望你", "希望", "请", "我偏好", "我习惯", "我总是", "默认");
    private static final List<String> SENSITIVE_WORDS = List.of(
            "密码", "密钥", "password", "api key", "api_key", "身份证", "银行卡");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern SECRET_KEY = Pattern.compile("sk-[A-Za-z0-9]{8,}");

    private final MemoryCandidateMapper candidateMapper;

    public MemoryExtractionService(MemoryCandidateMapper candidateMapper) {
        this.candidateMapper = candidateMapper;
    }

    /** 对话触发：只从用户明确表达的长期偏好或规则中提炼候选 */
    public void extractFromChat(Long userId, Long projectId, Long messageId, String content) {
        try {
            extract(userId, projectId, "CHAT", messageId,
                    messageId == null ? null : String.valueOf(messageId), content);
        } catch (RuntimeException ex) {
            log.warn("对话候选记忆提炼失败 userId={} messageId={} cause={}", userId, messageId, ex.getMessage());
        }
    }

    /** 回答反馈触发：评论含偏好信号时提炼候选 */
    public void extractFromFeedback(Long userId, Long feedbackId, String comment) {
        try {
            extract(userId, null, "FEEDBACK", feedbackId,
                    feedbackId == null ? null : String.valueOf(feedbackId), comment);
        } catch (RuntimeException ex) {
            log.warn("反馈候选记忆提炼失败 userId={} feedbackId={} cause={}", userId, feedbackId, ex.getMessage());
        }
    }

    /** 知识纠错触发：纠正说明含长期规则时提炼候选 */
    public void extractFromCorrection(Long userId, Long projectId, Long correctionId, String note) {
        try {
            extract(userId, projectId, "CORRECTION", correctionId,
                    correctionId == null ? null : String.valueOf(correctionId), note);
        } catch (RuntimeException ex) {
            log.warn("纠错候选记忆提炼失败 userId={} correctionId={} cause={}", userId, correctionId, ex.getMessage());
        }
    }

    private void extract(Long userId, Long projectId, String sourceType, Long sourceId,
                         String sourceRef, String text) {
        if (userId == null) {
            return;
        }
        CandidateDraft draft = analyze(text, projectId);
        if (draft == null) {
            return;
        }
        String hash = sha256(normalizeForHash(draft.content()));
        MemoryCandidate existing = candidateMapper.selectOne(new LambdaQueryWrapper<MemoryCandidate>()
                .eq(MemoryCandidate::getUserId, userId)
                .eq(MemoryCandidate::getContentHash, hash)
                .eq(MemoryCandidate::getDeleted, 0L)
                .last("LIMIT 1"));
        String evidence = text == null ? null : truncate(text.trim(), MAX_SOURCE_LENGTH);
        if (existing != null) {
            // 已拒绝或已确认的内容不重复打扰用户；待确认的只刷新来源与置信度
            if ("PENDING".equals(existing.getStatus())) {
                candidateMapper.update(null, new LambdaUpdateWrapper<MemoryCandidate>()
                        .eq(MemoryCandidate::getId, existing.getId())
                        .eq(MemoryCandidate::getStatus, "PENDING")
                        .set(MemoryCandidate::getEvidenceText, evidence)
                        .set(MemoryCandidate::getSourceType, sourceType)
                        .set(MemoryCandidate::getSourceId, sourceId)
                        .set(MemoryCandidate::getSourceRef, sourceRef)
                        .set(MemoryCandidate::getConfidence, DEFAULT_CONFIDENCE)
                        .setSql("version = version + 1"));
            }
            return;
        }
        MemoryCandidate row = new MemoryCandidate();
        row.setUserId(userId);
        row.setProjectId("PROJECT".equals(draft.scope()) ? projectId : null);
        row.setMemoryType(draft.memoryType());
        row.setScope(draft.scope());
        row.setTaskType(draft.taskType());
        row.setContent(draft.content());
        row.setContentHash(hash);
        row.setEvidenceText(evidence);
        row.setSourceType(sourceType);
        row.setSourceId(sourceId);
        row.setSourceRef(sourceRef);
        row.setConfidence(DEFAULT_CONFIDENCE);
        row.setStatus("PENDING");
        row.setExpiresAt(LocalDateTime.now().plusDays(CANDIDATE_TTL_DAYS));
        row.setVersion(0);
        row.setDeleted(0L);
        try {
            candidateMapper.insert(row);
        } catch (DuplicateKeyException ignored) {
            // 并发触发时由唯一键兜底，保留已存在候选
        }
    }

    /**
     * 规则分析：判断文本是否是长期偏好或规则，并归类类型与作用范围。
     * 不依赖数据库与模型，便于单元测试覆盖排除规则。
     */
    static CandidateDraft analyze(String raw, Long projectId) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.length() < MIN_TEXT_LENGTH || text.length() > MAX_SOURCE_LENGTH) {
            return null;
        }
        if (isOneTime(text) || isQuestion(text) || containsSensitive(text)) {
            return null;
        }
        if (!containsAny(text, LONG_TERM_MARKERS)) {
            return null;
        }
        String content = cleanContent(text);
        if (content.length() < MIN_TEXT_LENGTH) {
            return null;
        }
        content = truncate(content, MAX_CANDIDATE_LENGTH);

        String memoryType = classify(content);
        String taskType = detectTaskType(content);
        if ("PROJECT_CONTEXT".equals(memoryType) && projectId != null) {
            return new CandidateDraft(memoryType, "PROJECT", null, content);
        }
        if (taskType != null) {
            return new CandidateDraft(memoryType, "TASK_TYPE", taskType, content);
        }
        return new CandidateDraft(memoryType, "GLOBAL", null, content);
    }

    private static boolean isOneTime(String text) {
        if (text.startsWith("先")) {
            return true;
        }
        return containsAny(text, ONE_TIME_MARKERS);
    }

    private static boolean isQuestion(String text) {
        return text.endsWith("?") || text.endsWith("？") || text.endsWith("吗") || text.endsWith("呢")
                || text.contains("是否") || text.contains("为什么") || text.contains("怎么办")
                || text.contains("如何");
    }

    private static boolean containsSensitive(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (containsAny(lower, SENSITIVE_WORDS)) {
            return true;
        }
        return EMAIL.matcher(text).find() || PHONE.matcher(text).find() || SECRET_KEY.matcher(text).find();
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉引导性口头前缀与首尾标点，保留偏好内容本体 */
    private static String cleanContent(String text) {
        String content = text.trim();
        boolean stripped = true;
        while (stripped) {
            stripped = false;
            for (String prefix : CONTENT_PREFIXES) {
                if (content.startsWith(prefix) && content.length() > prefix.length()) {
                    content = content.substring(prefix.length()).trim();
                    stripped = true;
                }
            }
        }
        content = content.replaceAll("^[，,。.、；;：:\\s]+", "");
        content = content.replaceAll("[。.!！?？；;\\s]+$", "");
        return content.trim();
    }

    private static String classify(String content) {
        if (containsAny(content, List.of("项目", "课题", "本研究", "研究方向", "论文方向"))) {
            return "PROJECT_CONTEXT";
        }
        if (containsAny(content, List.of("规则", "统一", "一律", "必须", "标注", "草稿", "先展示", "不要自动", "禁止"))) {
            return "BEHAVIOR_RULE";
        }
        if (containsAny(content, List.of("科研", "实验", "可复现", "复现", "证据", "引用", "文献", "综述", "基线", "方法"))) {
            return "RESEARCH_PREFERENCE";
        }
        return "ANSWER_PREFERENCE";
    }

    private static String detectTaskType(String content) {
        if (content.contains("翻译")) {
            return "TRANSLATE";
        }
        if (content.contains("总结") || content.contains("摘要")) {
            return "SUMMARIZE";
        }
        if (content.contains("选区") || content.contains("选中")) {
            return "SELECTION_ASK";
        }
        if (content.contains("链接") && content.contains("收集")) {
            return "COLLECT_LINKS";
        }
        return null;
    }

    static String normalizeForHash(String content) {
        return content.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private static String truncate(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    /** 规则分析结果：类型、作用范围、任务类型与清洗后的内容 */
    record CandidateDraft(String memoryType, String scope, String taskType, String content) {
    }
}
