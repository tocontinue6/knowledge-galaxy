package com.researchos.importer;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.importer.dto.BatchImportRequest;
import com.researchos.importer.dto.BatchImportResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 批量导入接口：论文元数据、参考文献、科研成果，返回逐行校验结果。
 */
@Tag(name = "批量导入")
@RestController
@RequestMapping("/api/v1/import")
public class BatchImportController {

    private final BatchImportService importService;

    public BatchImportController(BatchImportService importService) {
        this.importService = importService;
    }

    @Operation(summary = "批量导入 CSV/JSON（论文元数据 / 参考文献 / 科研成果）")
    @WebLog
    @PostMapping("/batch")
    public Result<BatchImportResponse> importBatch(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @RequestBody BatchImportRequest request) {
        return Result.success(importService.importBatch(principal.userId(), principal.roleCode(),
                request));
    }
}
