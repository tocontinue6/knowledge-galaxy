package com.researchos.system;

import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.system.mapper.ProbeMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 系统探针：用于 Gate 0 验证"数据库连通 + 迁移生效 + MyBatis 查询可用"。
 * 不承载业务逻辑，切片 1 起可保留为运维自检接口。
 */
@Tag(name = "系统")
@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private final ProbeMapper probeMapper;

    public SystemController(ProbeMapper probeMapper) {
        this.probeMapper = probeMapper;
    }

    @Operation(summary = "自检：返回数据库表数量与任务数")
    @WebLog
    @GetMapping("/ping")
    public Result<Map<String, Object>> ping() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("app", "research-os");
        data.put("time", OffsetDateTime.now().toString());
        data.put("tableCount", probeMapper.countTables());
        data.put("taskCount", probeMapper.countTasks());
        return Result.success(data);
    }
}
