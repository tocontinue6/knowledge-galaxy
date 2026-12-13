package com.researchos.agent.usage;

import com.researchos.agent.usage.dto.UsageEstimateRequest;
import com.researchos.agent.usage.dto.UsageEstimateResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelCatalogService;
import com.researchos.model.ModelProfile;
import com.researchos.model.ModelProperties;
import com.researchos.model.mapper.ModelProfileMapper;
import com.researchos.project.mapper.ProjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 用量预估单元测试：动作固定开销、阈值确认、BYOK 分流与参数校验。
 */
@ExtendWith(MockitoExtension.class)
class UsageEstimatorTest {

    private static final long USER_ID = 33L;

    @Mock
    private PaperMapper paperMapper;
    @Mock
    private PaperPageMapper paperPageMapper;
    @Mock
    private ProjectPaperMapper projectPaperMapper;
    @Mock
    private ProjectMapper projectMapper;
    @Mock
    private ModelProfileMapper modelProfileMapper;
    @Mock
    private ModelCatalogService modelCatalogService;

    private ModelProperties modelProperties;
    private UsageEstimator estimator;

    @BeforeEach
    void setUp() {
        modelProperties = new ModelProperties();
        modelProperties.setChatModel("platform-model");
        modelProperties.setInputPriceMicros(1000);
        modelProperties.setOutputPriceMicros(2000);
        AgentUsageProperties usageProperties = new AgentUsageProperties();
        usageProperties.setUsageThresholdTokens(8000);
        estimator = new UsageEstimator(paperMapper, paperPageMapper, projectPaperMapper,
                projectMapper, modelProfileMapper, modelProperties, usageProperties,
                modelCatalogService);
    }

    @Test
    void summarizeOverThresholdShouldRequireConfirm() {
        mockPaperAccess();
        when(modelCatalogService.platformPricing(any())).thenReturn(Optional.empty());
        when(paperPageMapper.sumCharCountByPaper(12L)).thenReturn(16000L);

        UsageEstimateResponse response = estimator.estimate(USER_ID,
                new UsageEstimateRequest("SUMMARIZE", 12L, null, null, null));

        assertThat(response.estimatedPromptTokens()).isEqualTo(400 + 10000);
        assertThat(response.estimatedCompletionTokens()).isEqualTo(2000);
        assertThat(response.requiresConfirm()).isTrue();
        assertThat(response.billSource()).isEqualTo("PLATFORM");
        assertThat(response.estimatedCostMicros()).isEqualTo(14400);
    }

    @Test
    void selectionAskShouldUseSelectionLength() {
        mockPaperAccess();
        when(modelCatalogService.platformPricing(any())).thenReturn(Optional.empty());

        UsageEstimateResponse response = estimator.estimate(USER_ID,
                new UsageEstimateRequest("SELECTION_ASK", 12L, null,
                        new UsageEstimateRequest.Selection(3, 3, "abcdefghij", null, null), null));

        assertThat(response.sourceChars()).isEqualTo(10);
        assertThat(response.estimatedPromptTokens()).isEqualTo(800 + 7);
        assertThat(response.requiresConfirm()).isFalse();
    }

    @Test
    void byokProfileShouldMarkBillSource() {
        mockPaperAccess();
        when(paperPageMapper.sumCharCountByPaper(12L)).thenReturn(16000L);
        ModelProfile profile = new ModelProfile();
        profile.setId(9L);
        profile.setUserId(USER_ID);
        profile.setStatus("ACTIVE");
        profile.setModelName("my-model");
        profile.setInputPriceMicros(500L);
        profile.setOutputPriceMicros(500L);
        when(modelProfileMapper.selectOne(any())).thenReturn(profile);

        UsageEstimateResponse response = estimator.estimate(USER_ID,
                new UsageEstimateRequest("COLLECT_LINKS", 12L, null, null, 9L));

        assertThat(response.billSource()).isEqualTo("BYOK");
        assertThat(response.modelName()).isEqualTo("my-model");
    }

    @Test
    void translateWithoutTargetLanguageShouldFail() {
        assertThatThrownBy(() -> estimator.estimate(USER_ID,
                new UsageEstimateRequest("TRANSLATE", 12L, " ", null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("目标语言");
    }

    @Test
    void unknownActionShouldFail() {
        assertThatThrownBy(() -> estimator.estimate(USER_ID,
                new UsageEstimateRequest("UNKNOWN", 12L, null, null, null)))
                .isInstanceOf(BusinessException.class);
    }

    private void mockPaperAccess() {
        Paper paper = new Paper();
        paper.setId(12L);
        paper.setPageCount(3);
        paper.setDeleted(0L);
        when(paperMapper.selectById(12L)).thenReturn(paper);

        ProjectPaper link = new ProjectPaper();
        link.setProjectId(1L);
        link.setPaperId(12L);
        when(projectPaperMapper.selectList(any())).thenReturn(List.of(link));
        when(projectMapper.selectCount(any())).thenReturn(1L);
    }
}
