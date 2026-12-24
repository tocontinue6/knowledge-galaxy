package com.researchos.literature;

import com.researchos.audit.AuditService;
import com.researchos.literature.dto.ProjectCorePaperResponse;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectCorePaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 第 8 步：将任意项目论文设为当前核心论文时，只更新核心角色表，不删除/移动论文实体或旧核心的关联数据。
 */
@ExtendWith(MockitoExtension.class)
class ProjectCorePaperServiceTest {

    @Mock
    private ProjectCorePaperMapper corePaperMapper;
    @Mock
    private PaperMapper paperMapper;
    @Mock
    private PaperService paperService;
    @Mock
    private ProjectPaperService projectPaperService;
    @Mock
    private ProjectAccessGuard accessGuard;
    @Mock
    private AuditService auditService;

    private ProjectCorePaperService service;

    @BeforeEach
    void setUp() {
        service = new ProjectCorePaperService(corePaperMapper, paperMapper, paperService,
                projectPaperService, accessGuard, auditService);
    }

    @Test
    void setCurrentPromotesPaperAndPreservesPreviousCoreRole() {
        Paper target = new Paper();
        target.setId(22L);
        target.setTitle("Promoted Core Paper");
        target.setFileId(202L);
        target.setParseStatus("COMPLETED");
        target.setDeleted(0L);
        when(paperService.requireAccessibleInProject(6L, 22L, 2L, "USER")).thenReturn(target);

        ProjectCorePaper previous = new ProjectCorePaper();
        previous.setId(1L);
        previous.setProjectId(6L);
        previous.setPaperId(11L);
        previous.setIsCurrent(1);
        previous.setDeleted(0L);
        when(corePaperMapper.selectOne(any())).thenReturn(previous, (ProjectCorePaper) null);

        ProjectCorePaperResponse response = service.setCurrent(6L, 22L, 2L, "USER");

        assertThat(response.paperId()).isEqualTo(22L);
        assertThat(response.title()).isEqualTo("Promoted Core Paper");
        verify(corePaperMapper).update(isNull(), any());
        ArgumentCaptor<ProjectCorePaper> inserted = ArgumentCaptor.forClass(ProjectCorePaper.class);
        verify(corePaperMapper).insert(inserted.capture());
        assertThat(inserted.getValue().getPaperId()).isEqualTo(22L);
        assertThat(inserted.getValue().getIsCurrent()).isEqualTo(1);
        verify(corePaperMapper, never()).delete(any());
        verify(auditService).record(eq(2L), eq("PROJECT_CORE_PAPER_SET"), eq("PAPER"), eq(22L), anyMap());
    }
}
