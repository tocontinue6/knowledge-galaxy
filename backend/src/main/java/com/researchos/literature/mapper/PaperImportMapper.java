package com.researchos.literature.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 文献导入专用查询：项目内查重。
 * 归属校验已在业务层经 ProjectAccessGuard 完成，这里只按项目过滤关联表。
 */
@Mapper
public interface PaperImportMapper {

    /**
     * 同项目内是否已存在相同 DOI 或相同标题（忽略大小写）的文献，返回其 ID。
     */
    @Select("SELECT p.id FROM biz_paper p "
            + "JOIN biz_project_paper pp ON pp.paper_id = p.id AND pp.deleted = 0 "
            + "WHERE pp.project_id = #{projectId} AND p.deleted = 0 "
            + "AND ((#{doi,jdbcType=VARCHAR} IS NOT NULL AND p.doi IS NOT NULL "
            + "      AND LOWER(p.doi) = LOWER(#{doi,jdbcType=VARCHAR})) "
            + "  OR (#{title,jdbcType=VARCHAR} IS NOT NULL AND p.title IS NOT NULL "
            + "      AND LOWER(p.title) = LOWER(#{title,jdbcType=VARCHAR}))) "
            + "ORDER BY p.id LIMIT 1")
    Long selectDuplicatePaperId(@Param("projectId") Long projectId,
                                @Param("doi") String doi,
                                @Param("title") String title);
}
