package com.researchos.search;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.collab.ResearchGroup;
import com.researchos.collab.mapper.ResearchGroupMapper;
import com.researchos.common.result.PageResult;
import com.researchos.common.util.JsonUtils;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.search.dto.PublicAchievementItem;
import com.researchos.search.dto.PublicGroupItem;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 公开资源用例：只读、只暴露显式公开的数据（成果 public_visible=1、小组 PUBLIC+ACTIVE）。
 * 不按用户归属过滤，因此查询条件内固定带上公开条件，杜绝越权泄露。
 */
@Service
public class PublicResourceService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ResearchAchievementMapper achievementMapper;
    private final ResearchGroupMapper groupMapper;
    private final SysUserMapper sysUserMapper;

    public PublicResourceService(ResearchAchievementMapper achievementMapper,
                                 ResearchGroupMapper groupMapper, SysUserMapper sysUserMapper) {
        this.achievementMapper = achievementMapper;
        this.groupMapper = groupMapper;
        this.sysUserMapper = sysUserMapper;
    }

    public PageResult<PublicAchievementItem> listAchievements(String keyword, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalizedKeyword = normalizeKeyword(keyword);

        LambdaQueryWrapper<ResearchAchievement> wrapper = new LambdaQueryWrapper<ResearchAchievement>()
                .eq(ResearchAchievement::getDeleted, 0L)
                .eq(ResearchAchievement::getPublicVisible, 1)
                .orderByDesc(ResearchAchievement::getId);
        if (normalizedKeyword != null) {
            wrapper.and(w -> w.like(ResearchAchievement::getTitle, normalizedKeyword)
                    .or().like(ResearchAchievement::getVenue, normalizedKeyword)
                    .or().like(ResearchAchievement::getDescription, normalizedKeyword));
        }

        Page<ResearchAchievement> page = achievementMapper.selectPage(
                new Page<>(safePageNum, safePageSize), wrapper);
        List<PublicAchievementItem> records = page.getRecords().stream()
                .map(item -> new PublicAchievementItem(item.getId(), item.getTitle(),
                        item.getAchievementType(), item.getStatus(), item.getAchievedAt(),
                        item.getVenue(), item.getDescription()))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public PageResult<PublicGroupItem> listGroups(String keyword, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalizedKeyword = normalizeKeyword(keyword);

        LambdaQueryWrapper<ResearchGroup> wrapper = new LambdaQueryWrapper<ResearchGroup>()
                .eq(ResearchGroup::getDeleted, 0L)
                .eq(ResearchGroup::getStatus, "ACTIVE")
                .eq(ResearchGroup::getVisibility, "PUBLIC")
                .orderByDesc(ResearchGroup::getId);
        if (normalizedKeyword != null) {
            wrapper.and(w -> w.like(ResearchGroup::getName, normalizedKeyword)
                    .or().like(ResearchGroup::getResearchFields, normalizedKeyword)
                    .or().like(ResearchGroup::getDescription, normalizedKeyword));
        }

        Page<ResearchGroup> page = groupMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        Map<Long, String> mentorNames = loadMentorNames(page.getRecords());
        List<PublicGroupItem> records = page.getRecords().stream()
                .map(group -> new PublicGroupItem(group.getId(), group.getName(), group.getDescription(),
                        group.getResearchFields(), toKeywords(group.getKeywords()), group.getRecruitStatus(),
                        group.getRecruitCount(), group.getMaxMembers(),
                        mentorNames.getOrDefault(group.getMentorId(), "")))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /** 导师姓名批量查询，避免逐行查询造成 N+1 */
    private Map<Long, String> loadMentorNames(List<ResearchGroup> groups) {
        List<Long> mentorIds = groups.stream()
                .map(ResearchGroup::getMentorId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (mentorIds.isEmpty()) {
            return Map.of();
        }
        return sysUserMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getId, mentorIds)
                        .eq(SysUser::getDeleted, 0L))
                .stream()
                .collect(Collectors.toMap(SysUser::getId,
                        user -> user.getDisplayName() == null ? "" : user.getDisplayName(), (first, second) -> first));
    }

    private String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return keyword.trim();
    }

    private List<String> toKeywords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
