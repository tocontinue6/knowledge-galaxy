package com.researchos.project;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.project.mapper.ProjectMapper;
import org.springframework.stereotype.Component;

/**
 * 项目访问守卫：所有面向项目的接口必须经过这里，避免漏加归属校验造成越权。
 * ADMIN 可跨项目只读诊断，普通用户仅限自己的项目。
 */
@Component
public class ProjectAccessGuard {

    private final ProjectMapper projectMapper;

    public ProjectAccessGuard(ProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    public Project require(Long projectId, Long userId, String roleCode) {
        Project project = projectMapper.selectById(projectId);
        if (project == null || (project.getDeleted() != null && project.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目不存在或已删除");
        }
        if ("ADMIN".equals(roleCode)) {
            return project;
        }
        if (!project.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该项目");
        }
        return project;
    }
}
