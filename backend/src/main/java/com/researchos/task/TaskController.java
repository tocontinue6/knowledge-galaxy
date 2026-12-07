package com.researchos.task;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.task.dto.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 任务中心接口。
 */
@Tag(name = "任务")
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @Operation(summary = "分页查询任务")
    @WebLog
    @GetMapping
    public Result<PageResult<TaskResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                 @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(taskService.list(principal.userId(), status, pageNum, pageSize));
    }

    @Operation(summary = "任务详情")
    @WebLog
    @GetMapping("/{id}")
    public Result<TaskResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                    @PathVariable Long id) {
        return Result.success(taskService.get(id, principal.userId()));
    }

    @Operation(summary = "重试任务")
    @WebLog
    @PostMapping("/{id}/retry")
    public Result<TaskResponse> retry(@AuthenticationPrincipal AuthPrincipal principal,
                                      @PathVariable Long id) {
        return Result.success(taskService.retry(id, principal.userId()));
    }

    @Operation(summary = "取消任务")
    @WebLog
    @PostMapping("/{id}/cancel")
    public Result<TaskResponse> cancel(@AuthenticationPrincipal AuthPrincipal principal,
                                       @PathVariable Long id) {
        return Result.success(taskService.cancel(id, principal.userId()));
    }
}
