package com.researchos.file;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.file.dto.FolderCreateRequest;
import com.researchos.file.dto.FolderResponse;
import com.researchos.file.dto.FolderUpdateRequest;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.mapper.FolderMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * 文件夹用例。规则：
 * 1) 同项目同父目录下名称唯一（根目录 parentId = 0，同样参与唯一校验）；
 * 2) 只允许删除空目录；
 * 3) 移动不得指向自身或自身子孙，且不能跨项目。
 */
@Service
public class FolderService {

    private final FolderMapper folderMapper;
    private final FileMapper fileMapper;
    private final ProjectAccessGuard accessGuard;

    public FolderService(FolderMapper folderMapper, FileMapper fileMapper, ProjectAccessGuard accessGuard) {
        this.folderMapper = folderMapper;
        this.fileMapper = fileMapper;
        this.accessGuard = accessGuard;
    }

    public List<FolderResponse> list(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<FileFolder> folders = folderMapper.selectList(new LambdaQueryWrapper<FileFolder>()
                .eq(FileFolder::getProjectId, projectId)
                .eq(FileFolder::getDeleted, 0L)
                .orderByAsc(FileFolder::getParentId)
                .orderByAsc(FileFolder::getSortOrder)
                .orderByAsc(FileFolder::getId));
        return folders.stream()
                .map(f -> new FolderResponse(f.getId(), f.getProjectId(), f.getParentId(), f.getName(),
                        f.getSortOrder(), f.getCreatedAt()))
                .toList();
    }

    public FolderResponse create(Long projectId, Long userId, String roleCode, FolderCreateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        long parentId = request.parentId() == null ? 0L : request.parentId();
        validateParent(projectId, parentId);
        assertNameUnique(projectId, parentId, request.name().trim(), null);

        FileFolder folder = new FileFolder();
        folder.setProjectId(projectId);
        folder.setParentId(parentId);
        folder.setName(request.name().trim());
        folder.setSortOrder(0);
        folder.setFolderType("CUSTOM");
        folder.setCreatedBy(userId);
        folder.setUpdatedBy(userId);
        folderMapper.insert(folder);
        return toResponse(folderMapper.selectById(folder.getId()));
    }

    public FolderResponse update(Long folderId, Long userId, String roleCode, FolderUpdateRequest request) {
        FileFolder folder = requireFolder(folderId);
        accessGuard.require(folder.getProjectId(), userId, roleCode);

        long newParentId = request.parentId() == null ? folder.getParentId() : request.parentId();
        validateParent(folder.getProjectId(), newParentId);
        if (!Objects.equals(newParentId, folder.getParentId())) {
            assertNoCycle(folderId, newParentId);
        }
        assertNameUnique(folder.getProjectId(), newParentId, request.name().trim(), folderId);

        FileFolder patch = new FileFolder();
        patch.setId(folderId);
        patch.setName(request.name().trim());
        patch.setParentId(newParentId);
        patch.setSortOrder(request.sortOrder() == null ? folder.getSortOrder() : request.sortOrder());
        patch.setUpdatedBy(userId);
        folderMapper.updateById(patch);
        return toResponse(requireFolder(folderId));
    }

    public void delete(Long folderId, Long userId, String roleCode) {
        FileFolder folder = requireFolder(folderId);
        accessGuard.require(folder.getProjectId(), userId, roleCode);

        long children = folderMapper.selectCount(new LambdaQueryWrapper<FileFolder>()
                .eq(FileFolder::getProjectId, folder.getProjectId())
                .eq(FileFolder::getParentId, folderId)
                .eq(FileFolder::getDeleted, 0L));
        long files = fileMapper.selectCount(new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, folder.getProjectId())
                .eq(StoredFile::getFolderId, folderId)
                .eq(StoredFile::getDeleted, 0L));
        if (children > 0 || files > 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "目录非空，请先移动或删除其中的内容");
        }

        FileFolder patch = new FileFolder();
        patch.setId(folderId);
        patch.setDeleted(folderId);
        patch.setUpdatedBy(userId);
        folderMapper.updateById(patch);
    }

    public FileFolder requireFolder(Long folderId) {
        FileFolder folder = folderMapper.selectById(folderId);
        if (folder == null || (folder.getDeleted() != null && folder.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "目录不存在或已删除");
        }
        return folder;
    }

    public FileFolder requireInProject(Long folderId, Long projectId) {
        if (folderId == null || folderId == 0L) {
            return null;
        }
        FileFolder folder = requireFolder(folderId);
        if (!folder.getProjectId().equals(projectId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "目录不属于当前项目");
        }
        return folder;
    }

    private void validateParent(Long projectId, long parentId) {
        if (parentId == 0L) {
            return;
        }
        FileFolder parent = requireFolder(parentId);
        if (!parent.getProjectId().equals(projectId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "目标父目录不属于当前项目");
        }
    }

    private void assertNameUnique(Long projectId, long parentId, String name, Long excludeId) {
        LambdaQueryWrapper<FileFolder> wrapper = new LambdaQueryWrapper<FileFolder>()
                .eq(FileFolder::getProjectId, projectId)
                .eq(FileFolder::getParentId, parentId)
                .eq(FileFolder::getName, name)
                .eq(FileFolder::getDeleted, 0L);
        if (excludeId != null) {
            wrapper.ne(FileFolder::getId, excludeId);
        }
        if (folderMapper.selectCount(wrapper) > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "同级目录下已存在同名文件夹");
        }
    }

    /**
     * 从目标父目录向上回溯，若遇到自身则说明会形成环。
     */
    private void assertNoCycle(Long folderId, long newParentId) {
        long current = newParentId;
        int guard = 0;
        while (current != 0L && guard++ < 200) {
            if (current == folderId) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能把目录移动到自身或其子目录下");
            }
            FileFolder parent = folderMapper.selectById(current);
            if (parent == null) {
                return;
            }
            current = parent.getParentId() == null ? 0L : parent.getParentId();
        }
    }

    private FolderResponse toResponse(FileFolder folder) {
        return new FolderResponse(folder.getId(), folder.getProjectId(), folder.getParentId(), folder.getName(),
                folder.getSortOrder(), folder.getCreatedAt());
    }
}
