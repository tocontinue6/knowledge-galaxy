package com.researchos.literature.parse;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.file.StoredFile;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import org.springframework.stereotype.Component;

/**
 * 文献入库公共步骤：PDF 与 DOCX 解析流水线共用，
 * 避免两套管线各自维护 Paper 注册、项目关联与失败标记。
 */
@Component
public class PaperIngestSupport {

    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;

    public PaperIngestSupport(PaperMapper paperMapper, ProjectPaperMapper projectPaperMapper) {
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
    }

    /** 按 file_id 找到或创建 Paper，并把解析状态置为 PARSING */
    public Paper upsertPaper(StoredFile file, Long userId) {
        LambdaQueryWrapper<Paper> wrapper = new LambdaQueryWrapper<Paper>()
                .eq(Paper::getFileId, file.getId())
                .eq(Paper::getDeleted, 0L)
                .last("LIMIT 1");
        java.util.List<Paper> existing = paperMapper.selectList(wrapper);
        if (!existing.isEmpty()) {
            Paper paper = existing.get(0);
            Paper patch = new Paper();
            patch.setId(paper.getId());
            patch.setParseStatus("PARSING");
            paperMapper.updateById(patch);
            return paper;
        }
        Paper paper = new Paper();
        paper.setFileId(file.getId());
        paper.setTitle(stripExtension(file.getFileName()));
        paper.setParseStatus("PARSING");
        paper.setPageCount(0);
        paper.setChunkCount(0);
        paper.setCreatedBy(userId);
        paper.setUpdatedBy(userId);
        paperMapper.insert(paper);
        return paper;
    }

    /** 文献解析完成后建立项目关联，已存在则跳过 */
    public void ensureProjectLink(StoredFile file, Long paperId, Long userId) {
        ensureProjectLink(file.getProjectId(), paperId, userId);
    }

    /** 按项目与文献建立关联，已存在则跳过（外部导入同样复用） */
    public void ensureProjectLink(Long projectId, Long paperId, Long userId) {
        Long exists = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (exists != null && exists > 0) {
            return;
        }
        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paperId);
        link.setAddedBy(userId);
        link.setReadingStatus("UNREAD");
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);
    }

    public void markFailed(Long paperId) {
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setParseStatus("FAILED");
        paperMapper.updateById(patch);
    }

    public String stripExtension(String fileName) {
        if (fileName == null) {
            return "未命名文献";
        }
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
