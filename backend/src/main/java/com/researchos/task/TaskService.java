package com.researchos.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.task.dto.TaskResponse;
import com.researchos.task.mapper.TaskMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 任务用例。biz_task 是唯一事实源，Worker 通过数据库轮询领取任务，
 * 领取时用「条件更新 + 状态判断」保证同一任务不会被重复执行。
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ACTIVE_STATUS = Set.of("PENDING", "RUNNING");

    private final TaskMapper taskMapper;

    public TaskService(TaskMapper taskMapper) {
        this.taskMapper = taskMapper;
    }

    /**
     * 解析任务。去重依据是「同类型 + 同业务对象 + 进行中状态」，
     * 不写 dedup_key：该列有唯一索引，写常量会导致同一对象第二次入队冲突。
     */
    public TaskRecord createParseTask(Long projectId, Long userId, Long fileId) {
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "PARSE")
                .eq(TaskRecord::getBusinessId, fileId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("PARSE");
        task.setBusinessId(fileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(3);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("解析任务已创建 taskId={} fileId={}", task.getId(), fileId);
        return task;
    }

    /**
     * 文献摘要任务。同一文献、同一模型存在进行中的摘要任务时直接复用；
     * 模型作为快照写入任务，重试时沿用，避免账号默认变更影响进行中任务。
     */
    public TaskRecord createSummaryTask(Long userId, Long paperId) {
        return createSummaryTask(userId, null, paperId, null);
    }

    public TaskRecord createSummaryTask(Long userId, Long paperId, Long modelProfileId) {
        return createSummaryTask(userId, null, paperId, modelProfileId);
    }

    public TaskRecord createSummaryTask(Long userId, Long projectId, Long paperId, Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "SUMMARY")
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("SUMMARY");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("摘要任务已创建 taskId={} paperId={}", task.getId(), paperId);
        return task;
    }

    /**
     * @param force 兼容旧调用，当前不再区分：去重统一按「类型 + 业务对象 + 进行中」判断
     */
    public TaskRecord createParseTask(Long projectId, Long userId, Long fileId, boolean force) {
        return createParseTask(projectId, userId, fileId);
    }

    /**
     * 全文翻译任务。同一份译文存在进行中任务时直接复用；
     * businessId 为 biz_document_translation.id，便于断点续译。
     */
    public TaskRecord createTranslateTask(Long userId, Long projectId, Long translationId) {
        // 翻译任务的模型快照已写在 biz_document_translation，任务侧留空避免重复存储
        return createDocumentTask(userId, projectId, "TRANSLATE", translationId, 2, null);
    }

    /**
     * 文献内链接收集任务。同一文献、同一模型存在进行中任务时直接复用。
     */
    public TaskRecord createLinkTask(Long userId, Long projectId, Long paperId) {
        return createLinkTask(userId, projectId, paperId, null);
    }

    public TaskRecord createLinkTask(Long userId, Long projectId, Long paperId, Long modelProfileId) {
        return createDocumentTask(userId, projectId, "COLLECT_LINKS", paperId, 2, modelProfileId);
    }

    /** 任务幂等键包含模型快照：换模型后重新入队，不错误复用另一模型的进行中任务 */
    private void applyModelFilter(LambdaQueryWrapper<TaskRecord> wrapper, Long modelProfileId) {
        if (modelProfileId == null) {
            wrapper.isNull(TaskRecord::getModelProfileId);
        } else {
            wrapper.eq(TaskRecord::getModelProfileId, modelProfileId);
        }
    }

    private TaskRecord createDocumentTask(Long userId, Long projectId, String taskType,
                                          Long businessId, int maxRetry, Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, taskType)
                .eq(TaskRecord::getBusinessId, businessId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType(taskType);
        task.setBusinessId(businessId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(maxRetry);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("{} 任务已创建 taskId={} businessId={}", taskType, task.getId(), businessId);
        return task;
    }

    /**
     * 知识抽取任务。去重维度是「项目 + 文献」：同一文献关联多个项目时分别抽取，
     * 避免一个项目的进行中任务被另一个项目复用而漏抽。
     */
    public TaskRecord createKnowledgeTask(Long projectId, Long userId, Long paperId) {
        return createKnowledgeTask(projectId, userId, paperId, null);
    }

    public TaskRecord createKnowledgeTask(Long projectId, Long userId, Long paperId,
                                          Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "KNOWLEDGE")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("KNOWLEDGE");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("知识抽取任务已创建 taskId={} paperId={}", task.getId(), paperId);
        return task;
    }

    /**
     * 单篇论文知识图谱解析任务（阶段 3 新链路）：全文理解 → 四板块提取 → 层级组装 → 语义关联 → 校验。
     * 去重维度是「项目 + 论文 + 模型快照」：同一论文关联多个项目时分别执行，互不复用。
     */
    public TaskRecord createPaperGraphTask(Long projectId, Long userId, Long paperId, Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "PAPER_GRAPH")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("PAPER_GRAPH");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(3);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("单篇论文图谱解析任务已创建 taskId={} projectId={} paperId={}",
                task.getId(), projectId, paperId);
        return task;
    }

    /**
     * 单篇论文研究主线生成任务：仅由用户主动点击触发，不随层级图谱自动生成。
     * 去重维度：项目 + 论文 + 模型快照。
     */
    public TaskRecord createMainlineTask(Long projectId, Long userId, Long paperId, Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "PAPER_MAINLINE")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("PAPER_MAINLINE");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("研究主线生成任务已创建 taskId={} projectId={} paperId={}",
                task.getId(), projectId, paperId);
        return task;
    }

    /**
     * 论文关联候选 AI 精筛任务（第 1 步）：覆盖向前追溯参考文献与向后追踪被引文献。
     * 去重维度：项目 + 核心论文 + 模型快照；candidateIds 非空时写入 outputData 作为本次处理范围。
     */
    public TaskRecord createCandidateScreeningTask(Long projectId, Long userId, Long paperId,
                                                   Long modelProfileId, List<Long> candidateIds) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "CANDIDATE_SCREENING")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("CANDIDATE_SCREENING");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        if (candidateIds != null && !candidateIds.isEmpty()) {
            task.setOutputData(JsonUtils.toJson(Map.of("candidateIds", candidateIds)));
        }
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("候选论文 AI 精筛任务已创建 taskId={} projectId={} paperId={} candidateCount={}",
                task.getId(), projectId, paperId, candidateIds == null ? "ALL" : candidateIds.size());
        return task;
    }

    /**
     * 关联论文基础研究信息提取任务（第 2 步）：businessId = biz_paper.id。
     * 去重维度：项目 + 文献 + 模型快照；纳入后自动触发与手动重新提取共用。
     */
    public TaskRecord createBasicExtractionTask(Long projectId, Long userId, Long paperId, Long modelProfileId) {
        LambdaQueryWrapper<TaskRecord> wrapper = new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "BASIC_EXTRACTION")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getBusinessId, paperId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS);
        applyModelFilter(wrapper, modelProfileId);
        List<TaskRecord> existing = taskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("BASIC_EXTRACTION");
        task.setBusinessId(paperId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("基础研究信息提取任务已创建 taskId={} projectId={} paperId={}",
                task.getId(), projectId, paperId);
        return task;
    }

    /**
     * 核心论文与关联论文重要研究关系分析任务（第 3 步）：
     * businessId = 关联论文 ID，dedupKey 绑定核心论文 + 关联论文，outputData 保存两者与来源候选。
     */
    public TaskRecord createResearchRelationTask(Long projectId, Long userId, Long corePaperId,
                                                 Long relatedPaperId, Long referenceId, Long modelProfileId) {
        String dedupKey = "relation:" + corePaperId + ":" + relatedPaperId;
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "RESEARCH_RELATION")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getDedupKey, dedupKey)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("corePaperId", corePaperId);
        payload.put("relatedPaperId", relatedPaperId);
        payload.put("referenceId", referenceId);
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("RESEARCH_RELATION");
        task.setBusinessId(relatedPaperId);
        task.setModelProfileId(modelProfileId);
        task.setDedupKey(dedupKey);
        task.setOutputData(JsonUtils.toJson(payload));
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("研究关系分析任务已创建 taskId={} projectId={} corePaperId={} relatedPaperId={}",
                task.getId(), projectId, corePaperId, relatedPaperId);
        return task;
    }

    /**
     * 跨论文知识关联匹配任务：businessId = biz_cross_paper_task.id。
     * 幂等去重由调用方按项目/论文的进行中跨论文任务记录完成。
     */
    public TaskRecord createCrossPaperMatchTask(Long projectId, Long userId, Long crossTaskId,
                                                Long modelProfileId) {
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("CROSS_PAPER_MATCH");
        task.setBusinessId(crossTaskId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("跨论文知识关联任务已创建 taskId={} crossTaskId={} projectId={}",
                task.getId(), crossTaskId, projectId);
        return task;
    }

    /**
     * Zotero 导入任务：businessId = biz_zotero_import_job.id；
     * 同一批次存在进行中任务时复用，项目级并发由导入服务在创建批次时拦截。
     */
    public TaskRecord createZoteroImportTask(Long projectId, Long userId, Long jobId) {
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "ZOTERO_IMPORT")
                .eq(TaskRecord::getBusinessId, jobId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("ZOTERO_IMPORT");
        task.setBusinessId(jobId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(1);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("Zotero 导入任务已创建 taskId={} jobId={} projectId={}", task.getId(), jobId, projectId);
        return task;
    }

    /** Zotero 同步任务：businessId = biz_user_integration.id；同一连接存在进行中任务时复用 */
    public TaskRecord createZoteroSyncTask(Long userId, Long integrationId) {
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "ZOTERO_SYNC")
                .eq(TaskRecord::getBusinessId, integrationId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setTaskType("ZOTERO_SYNC");
        task.setBusinessId(integrationId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(1);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("Zotero 同步任务已创建 taskId={} integrationId={}", task.getId(), integrationId);
        return task;
    }

    /** 当前项目是否存在进行中的项目图谱构建任务 */
    public boolean hasActiveProjectGraphBuild(Long projectId) {
        Long count = taskMapper.selectCount(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "PROJECT_GRAPH_BUILD")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS));
        return count != null && count > 0;
    }

    /**
     * 项目级知识图谱构建任务：同一项目同一时间仅允许一个进行中构建。
     * businessId = 项目图谱版本 ID。
     */
    public TaskRecord createProjectGraphBuildTask(Long projectId, Long userId, Long versionId,
                                                  Long modelProfileId) {
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "PROJECT_GRAPH_BUILD")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "当前项目已有进行中的项目图谱构建任务");
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("PROJECT_GRAPH_BUILD");
        task.setBusinessId(versionId);
        task.setModelProfileId(modelProfileId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("项目图谱构建任务已创建 taskId={} projectId={} versionId={}",
                task.getId(), projectId, versionId);
        return task;
    }

    /**
     * 图谱投影全量回填任务：复用 biz_task，同项目存在进行中任务时返回状态冲突。
     * businessId 与 projectId 同为项目 ID，便于 Worker 直接定位。
     */
    public TaskRecord createGraphBackfillTask(Long projectId, Long userId) {
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "GRAPH_PROJECTION_BACKFILL")
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "同项目已有图谱投影回填或重建任务");
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("GRAPH_PROJECTION_BACKFILL");
        task.setBusinessId(projectId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(1);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("图谱投影回填任务已创建 taskId={} projectId={}", task.getId(), projectId);
        return task;
    }

    /**
     * 记录最后完成的阶段。失败重试只重置进度，不清空阶段与阶段产物。
     */
    public void updateStage(Long taskId, String stage, int progress) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getCurrentStage, stage)
                .set(TaskRecord::getProgress, progress));
    }

    /** 阶段产物落库（如本次任务创建的节点 ID），供失败重试时续跑 */
    public void saveOutputData(Long taskId, String outputData) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getOutputData, outputData));
    }

    /**
     * 向量生成任务。paperId 为空表示重建整个项目；同一对象存在进行中任务时复用。
     */
    public TaskRecord createEmbeddingTask(Long userId, Long projectId, Long paperId) {
        long businessId = paperId == null ? 0L : paperId;
        List<TaskRecord> existing = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getTaskType, "EMBEDDING")
                .eq(TaskRecord::getBusinessId, businessId)
                .eq(TaskRecord::getProjectId, projectId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, ACTIVE_STATUS)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        TaskRecord task = new TaskRecord();
        task.setUserId(userId);
        task.setProjectId(projectId);
        task.setTaskType("EMBEDDING");
        task.setBusinessId(businessId);
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(2);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        if (task.getClientIp() == null) {
            task.setClientIp(com.researchos.common.util.ClientIpContext.current());
        }
        taskMapper.insert(task);
        log.info("向量任务已创建 taskId={} projectId={} paperId={}", task.getId(), projectId, businessId);
        return task;
    }

    public PageResult<TaskResponse> list(Long userId, String status, int pageNum, int pageSize) {        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<TaskRecord> page = taskMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<TaskRecord>()
                        .eq(TaskRecord::getUserId, userId)
                        .eq(TaskRecord::getDeleted, 0L)
                        .eq(status != null && !status.isBlank(), TaskRecord::getStatus, status)
                        .orderByDesc(TaskRecord::getId));
        List<TaskResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public TaskResponse get(Long taskId, Long userId) {
        return toResponse(requireOwned(taskId, userId));
    }

    public TaskResponse retry(Long taskId, Long userId) {
        TaskRecord task = requireOwned(taskId, userId);
        if (!"FAILED".equals(task.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "只有失败的任务可以重试");
        }
        int retryCount = task.getRetryCount() == null ? 0 : task.getRetryCount();
        int maxRetry = task.getMaxRetry() == null ? 0 : task.getMaxRetry();
        if (retryCount >= maxRetry) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "重试次数已达上限");
        }
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getStatus, "PENDING")
                .set(TaskRecord::getRetryCount, retryCount + 1)
                .set(TaskRecord::getProgress, 0)
                .set(TaskRecord::getErrorMessage, null)
                .set(TaskRecord::getStartedAt, null)
                .set(TaskRecord::getFinishedAt, null)
                .set(TaskRecord::getUpdatedBy, userId));
        return toResponse(taskMapper.selectById(taskId));
    }

    public TaskResponse cancel(Long taskId, Long userId) {
        TaskRecord task = requireOwned(taskId, userId);
        if (!ACTIVE_STATUS.contains(task.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "当前状态不允许取消");
        }
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getStatus, "CANCELLED")
                .set(TaskRecord::getFinishedAt, LocalDateTime.now())
                .set(TaskRecord::getUpdatedBy, userId));
        return toResponse(taskMapper.selectById(taskId));
    }

    public TaskResponse toResponse(TaskRecord task) {
        return new TaskResponse(task.getId(), task.getProjectId(), task.getTaskType(), task.getBusinessId(),
                task.getStatus(), task.getCurrentStage(), task.getProgress(), task.getRetryCount(),
                task.getMaxRetry(), task.getErrorMessage(), task.getStartedAt(), task.getFinishedAt(),
                task.getCreatedAt());
    }

    public TaskRecord requireOwned(Long taskId, Long userId) {
        TaskRecord task = taskMapper.selectById(taskId);
        if (task == null || (task.getDeleted() != null && task.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "任务不存在");
        }
        if (!task.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该任务");
        }
        return task;
    }

    public TaskRecord findLatestParseTask(Long fileId) {
        List<TaskRecord> tasks = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getBusinessId, fileId)
                .eq(TaskRecord::getTaskType, "PARSE")
                .eq(TaskRecord::getDeleted, 0L)
                .orderByDesc(TaskRecord::getId)
                .last("LIMIT 1"));
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    // ---- Worker 使用的方法 ----

    /** 启动恢复：查询上一个进程遗留的 RUNNING 任务 */
    public List<TaskRecord> listRunningTasks() {
        return taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getStatus, "RUNNING")
                .eq(TaskRecord::getDeleted, 0L)
                .orderByAsc(TaskRecord::getId));
    }

    /** 启动恢复：把被服务重启中断的 RUNNING 任务重新排队，允许从已保存阶段继续执行 */
    public void requeueInterruptedTask(Long taskId) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .eq(TaskRecord::getStatus, "RUNNING")
                .set(TaskRecord::getStatus, "PENDING")
                .set(TaskRecord::getProgress, 0)
                .set(TaskRecord::getStartedAt, null)
                .set(TaskRecord::getErrorMessage, null));
    }

    public TaskRecord claimNext() {
        List<TaskRecord> pending = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getStatus, "PENDING")
                .eq(TaskRecord::getDeleted, 0L)
                .orderByAsc(TaskRecord::getId)
                .last("LIMIT 1"));
        if (pending.isEmpty()) {
            return null;
        }
        TaskRecord candidate = pending.get(0);
        int affected = taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, candidate.getId())
                .eq(TaskRecord::getStatus, "PENDING")
                .set(TaskRecord::getStatus, "RUNNING")
                .set(TaskRecord::getProgress, 10)
                .set(TaskRecord::getStartedAt, LocalDateTime.now()));
        return affected == 1 ? taskMapper.selectById(candidate.getId()) : null;
    }

    public void markCompleted(Long taskId, int progress) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getStatus, "COMPLETED")
                .set(TaskRecord::getProgress, progress)
                .set(TaskRecord::getFinishedAt, LocalDateTime.now()));
    }

    public void markFailed(Long taskId, String message) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getStatus, "FAILED")
                .set(TaskRecord::getErrorMessage, truncate(message))
                .set(TaskRecord::getFinishedAt, LocalDateTime.now()));
    }

    public void updateProgress(Long taskId, int progress) {
        taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getId, taskId)
                .set(TaskRecord::getProgress, progress));
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
