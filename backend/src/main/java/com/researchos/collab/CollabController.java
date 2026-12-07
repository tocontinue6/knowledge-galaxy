package com.researchos.collab;

import com.researchos.auth.AuthPrincipal;
import com.researchos.collab.dto.AnnouncementCreateRequest;
import com.researchos.collab.dto.AnnouncementReadStatusResponse;
import com.researchos.collab.dto.AnnouncementResponse;
import com.researchos.collab.dto.AnnouncementUpdateRequest;
import com.researchos.collab.dto.ApplicationReviewRequest;
import com.researchos.collab.dto.DiscussionCreateRequest;
import com.researchos.collab.dto.DiscussionResponse;
import com.researchos.collab.dto.ExitRequestReviewRequest;
import com.researchos.collab.dto.GroupApplicationCreateRequest;
import com.researchos.collab.dto.GroupApplicationResponse;
import com.researchos.collab.dto.GroupCreateRequest;
import com.researchos.collab.dto.GroupExitRequestCreateRequest;
import com.researchos.collab.dto.GroupExitRequestResponse;
import com.researchos.collab.dto.GroupMemberResponse;
import com.researchos.collab.dto.GroupPaperCreateRequest;
import com.researchos.collab.dto.GroupPaperResponse;
import com.researchos.collab.dto.GroupResponse;
import com.researchos.collab.dto.GroupUpdateRequest;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 科研小组接口：发现/我的小组、成员、申请审核、共享文献、讨论、公告。
 * 权限校验一律在 CollabService 内完成，Controller 只做参数转交。
 */
@Tag(name = "科研小组")
@RestController
@RequestMapping("/api/v1/groups")
public class CollabController {

    private final CollabService collabService;

    public CollabController(CollabService collabService) {
        this.collabService = collabService;
    }

    @Operation(summary = "发现公开小组")
    @WebLog
    @GetMapping("/discover")
    public Result<PageResult<GroupResponse>> discover(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "12") int pageSize) {
        return Result.success(collabService.discover(keyword, principal.userId(), principal.roleCode(),
                pageNum, pageSize));
    }

    @Operation(summary = "我创建或加入的小组")
    @WebLog
    @GetMapping("/mine")
    public Result<PageResult<GroupResponse>> mine(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "12") int pageSize) {
        return Result.success(collabService.mine(principal.userId(), principal.roleCode(), pageNum, pageSize));
    }

    @Operation(summary = "创建科研小组（认证导师或管理员）")
    @WebLog
    @PostMapping
    public Result<GroupResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                        @Valid @RequestBody GroupCreateRequest request) {
        return Result.success(collabService.create(principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "小组详情")
    @WebLog
    @GetMapping("/{id}")
    public Result<GroupResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                     @PathVariable Long id) {
        return Result.success(collabService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑小组资料（导师/组长/管理员）")
    @WebLog
    @PutMapping("/{id}")
    public Result<GroupResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long id,
                                        @Valid @RequestBody GroupUpdateRequest request) {
        return Result.success(collabService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "解散小组（导师/管理员，软删除并通知成员）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        collabService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "小组成员列表")
    @WebLog
    @GetMapping("/{id}/members")
    public Result<List<GroupMemberResponse>> members(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long id) {
        return Result.success(collabService.members(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "移除小组成员（导师/管理员）")
    @WebLog
    @DeleteMapping("/{id}/members/{userId}")
    public Result<Void> removeMember(@AuthenticationPrincipal AuthPrincipal principal,
                                     @PathVariable Long id,
                                     @PathVariable Long userId) {
        collabService.removeMember(id, userId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "申请加入小组")
    @WebLog
    @PostMapping("/{id}/applications")
    public Result<GroupApplicationResponse> apply(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @Valid @RequestBody GroupApplicationCreateRequest request) {
        return Result.success(collabService.apply(id, principal.userId(), request));
    }

    @Operation(summary = "小组加入申请列表（导师/管理员）")
    @WebLog
    @GetMapping("/{id}/applications")
    public Result<PageResult<GroupApplicationResponse>> applications(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(collabService.applications(id, principal.userId(), principal.roleCode(),
                status, pageNum, pageSize));
    }

    @Operation(summary = "通过加入申请")
    @WebLog
    @PostMapping("/{id}/applications/{applicationId}/approve")
    public Result<GroupApplicationResponse> approveApplication(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long applicationId,
            @RequestBody(required = false) ApplicationReviewRequest request) {
        return Result.success(collabService.approveApplication(id, applicationId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "驳回加入申请")
    @WebLog
    @PostMapping("/{id}/applications/{applicationId}/reject")
    public Result<GroupApplicationResponse> rejectApplication(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long applicationId,
            @RequestBody(required = false) ApplicationReviewRequest request) {
        return Result.success(collabService.rejectApplication(id, applicationId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "小组共享文献列表")
    @WebLog
    @GetMapping("/{id}/papers")
    public Result<PageResult<GroupPaperResponse>> papers(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(collabService.papers(id, principal.userId(), principal.roleCode(),
                pageNum, pageSize));
    }

    @Operation(summary = "共享文献到小组")
    @WebLog
    @PostMapping("/{id}/papers")
    public Result<GroupPaperResponse> sharePaper(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody GroupPaperCreateRequest request) {
        return Result.success(collabService.sharePaper(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "撤销共享文献")
    @WebLog
    @DeleteMapping("/{id}/papers/{linkId}")
    public Result<Void> removePaper(@AuthenticationPrincipal AuthPrincipal principal,
                                    @PathVariable Long id,
                                    @PathVariable Long linkId) {
        collabService.removePaper(id, linkId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "小组讨论列表")
    @WebLog
    @GetMapping("/{id}/discussions")
    public Result<List<DiscussionResponse>> discussions(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long id,
                                                         @RequestParam(required = false) Long paperId) {
        return Result.success(collabService.discussions(id, principal.userId(), principal.roleCode(), paperId));
    }

    @Operation(summary = "发起小组讨论")
    @WebLog
    @PostMapping("/{id}/discussions")
    public Result<DiscussionResponse> createDiscussion(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id,
                                                       @Valid @RequestBody DiscussionCreateRequest request) {
        return Result.success(collabService.createDiscussion(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "删除小组讨论（作者或导师）")
    @WebLog
    @DeleteMapping("/{id}/discussions/{discussionId}")
    public Result<Void> deleteDiscussion(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @PathVariable Long discussionId) {
        collabService.deleteDiscussion(id, discussionId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "我提交的退出申请")
    @WebLog
    @GetMapping("/exit-requests/mine")
    public Result<PageResult<GroupExitRequestResponse>> myExitRequests(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(collabService.myExitRequests(principal.userId(), pageNum, pageSize));
    }

    @Operation(summary = "提交退出小组申请")
    @WebLog
    @PostMapping("/{id}/exit-requests")
    public Result<GroupExitRequestResponse> submitExitRequest(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody GroupExitRequestCreateRequest request) {
        return Result.success(collabService.submitExitRequest(id, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "退出申请列表（导师/管理员）")
    @WebLog
    @GetMapping("/{id}/exit-requests")
    public Result<PageResult<GroupExitRequestResponse>> exitRequests(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(collabService.exitRequests(id, principal.userId(), principal.roleCode(),
                status, pageNum, pageSize));
    }

    @Operation(summary = "通过退出申请（导师/管理员，成员转为 LEFT 并软删除成员关系）")
    @WebLog
    @PostMapping("/{id}/exit-requests/{requestId}/approve")
    public Result<GroupExitRequestResponse> approveExitRequest(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long requestId) {
        return Result.success(collabService.approveExitRequest(id, requestId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "驳回退出申请（导师/管理员，必须填写驳回说明）")
    @WebLog
    @PostMapping("/{id}/exit-requests/{requestId}/reject")
    public Result<GroupExitRequestResponse> rejectExitRequest(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long requestId,
            @Valid @RequestBody(required = false) ExitRequestReviewRequest request) {
        return Result.success(collabService.rejectExitRequest(id, requestId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "标记公告已读（幂等）")
    @WebLog
    @PostMapping("/{id}/announcements/{announcementId}/read")
    public Result<Void> markAnnouncementRead(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id,
                                             @PathVariable Long announcementId) {
        collabService.markAnnouncementRead(id, announcementId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "公告已读情况（导师/管理员）")
    @WebLog
    @GetMapping("/{id}/announcements/{announcementId}/read-status")
    public Result<AnnouncementReadStatusResponse> announcementReadStatus(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long announcementId) {
        return Result.success(collabService.announcementReadStatus(id, announcementId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "小组公告列表")
    @WebLog
    @GetMapping("/{id}/announcements")
    public Result<List<AnnouncementResponse>> announcements(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @PathVariable Long id) {
        return Result.success(collabService.announcements(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "发布小组公告（导师/管理员）")
    @WebLog
    @PostMapping("/{id}/announcements")
    public Result<AnnouncementResponse> createAnnouncement(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody AnnouncementCreateRequest request) {
        return Result.success(collabService.createAnnouncement(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "编辑小组公告（导师/管理员）")
    @WebLog
    @PutMapping("/{id}/announcements/{announcementId}")
    public Result<AnnouncementResponse> updateAnnouncement(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long announcementId,
            @Valid @RequestBody AnnouncementUpdateRequest request) {
        return Result.success(collabService.updateAnnouncement(id, announcementId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除小组公告（导师/管理员）")
    @WebLog
    @DeleteMapping("/{id}/announcements/{announcementId}")
    public Result<Void> deleteAnnouncement(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long id,
                                           @PathVariable Long announcementId) {
        collabService.deleteAnnouncement(id, announcementId, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
