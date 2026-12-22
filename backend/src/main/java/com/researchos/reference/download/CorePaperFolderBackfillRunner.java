package com.researchos.reference.download;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时回填历史核心论文目录：把已存在论文的 PDF 归位到“核心论文文件夹/核心论文标题.pdf”，
 * 便于阶段 9 之前已上传的论文也符合统一目录规则。幂等，已归位或非 PDF 会跳过。
 */
@Component
public class CorePaperFolderBackfillRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CorePaperFolderBackfillRunner.class);
    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final CorePaperFolderService corePaperFolderService;
    private final ReferenceDownloadProperties properties;

    public CorePaperFolderBackfillRunner(PaperMapper paperMapper, ProjectPaperMapper projectPaperMapper,
                                         CorePaperFolderService corePaperFolderService,
                                         ReferenceDownloadProperties properties) {
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.corePaperFolderService = corePaperFolderService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isCoreFolderBackfillEnabled()) {
            return;
        }
        try {
            List<Paper> papers = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                    .isNotNull(Paper::getFileId)
                    .eq(Paper::getDeleted, 0L));
            if (papers == null || papers.isEmpty()) {
                return;
            }
            int organized = 0;
            int skipped = 0;
            for (Paper paper : papers) {
                try {
                    Long projectId = resolveProjectId(paper.getId());
                    if (projectId == null) {
                        skipped++;
                        continue;
                    }
                    corePaperFolderService.syncPaperFolder(projectId, paper, null);
                    organized++;
                } catch (RuntimeException ex) {
                    skipped++;
                    log.warn("历史核心论文文件夹回填跳过 paperId={} error={}", paper.getId(), ex.getMessage());
                }
            }
            log.info("历史核心论文文件夹回填完成 total={} processed={} skipped={}",
                    papers.size(), organized, skipped);
        } catch (RuntimeException ex) {
            log.warn("历史核心论文文件夹回填失败：{}", ex.getMessage());
        }
    }

    /** 文献不直接带 project_id，经 biz_project_paper 取最早的有效项目归属。 */
    private Long resolveProjectId(Long paperId) {
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L)
                .orderByAsc(ProjectPaper::getId)
                .last("LIMIT 1"));
        return links == null || links.isEmpty() ? null : links.get(0).getProjectId();
    }
}
