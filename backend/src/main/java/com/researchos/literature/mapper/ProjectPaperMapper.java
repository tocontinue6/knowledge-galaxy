package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.dto.PaperListRow;
import com.researchos.literature.dto.ProjectPaperRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 项目-文献关联 Mapper，含文献中心需要的联表查询。
 * 全局文献列表必须经 biz_project_paper -> biz_project 过滤归属，paper 本身无 project_id。
 */
@Mapper
public interface ProjectPaperMapper extends BaseMapper<ProjectPaper> {

    @Select("SELECT pp.id AS link_id, pp.paper_id, p.file_id, pp.folder_id, p.title, p.authors, "
            + "p.publication_year, p.journal, p.doi, "
            + "p.parse_status, p.page_count, pp.reading_status, pp.tags, pp.is_favorite, pp.last_read_page, "
            + "pp.created_at AS added_at "
            + "FROM biz_project_paper pp "
            + "JOIN biz_paper p ON p.id = pp.paper_id AND p.deleted = 0 "
            + "WHERE pp.project_id = #{projectId} AND pp.deleted = 0 "
            + "AND (#{keyword,jdbcType=VARCHAR} IS NULL OR p.title LIKE CONCAT('%', #{keyword,jdbcType=VARCHAR}, '%')) "
            + "AND (#{readingStatus,jdbcType=VARCHAR} IS NULL OR pp.reading_status = #{readingStatus,jdbcType=VARCHAR}) "
            + "AND (#{favorite,jdbcType=INTEGER} IS NULL OR pp.is_favorite = #{favorite,jdbcType=INTEGER}) "
            + "ORDER BY pp.id DESC")
    IPage<ProjectPaperRow> selectProjectPapers(IPage<ProjectPaperRow> page,
                                               @Param("projectId") Long projectId,
                                               @Param("keyword") String keyword,
                                               @Param("readingStatus") String readingStatus,
                                               @Param("favorite") Integer favorite);

    /** 当前文件夹下无全文的仅元数据文献（DOI/标识符导入后尚未获取 PDF 的条目） */
    @Select("SELECT pp.id AS link_id, pp.paper_id, p.file_id, pp.folder_id, p.title, p.authors, "
            + "p.publication_year, p.journal, p.doi, p.parse_status, p.page_count, pp.reading_status, "
            + "pp.tags, pp.is_favorite, pp.last_read_page, pp.created_at AS added_at "
            + "FROM biz_project_paper pp "
            + "JOIN biz_paper p ON p.id = pp.paper_id AND p.deleted = 0 "
            + "WHERE pp.project_id = #{projectId} AND pp.deleted = 0 "
            + "AND pp.folder_id = #{folderId} AND p.file_id IS NULL "
            + "ORDER BY pp.id DESC")
    java.util.List<ProjectPaperRow> selectMetadataOnlyByFolder(@Param("projectId") Long projectId,
                                                               @Param("folderId") Long folderId);

    /**
     * 全局文献：返回"创建者本人"或"关联到本人项目"的文献（ADMIN 传 null 表示不限）。
     * 孤儿文献（全部关联被解除）对创建者仍然可见，否则会永久失联。
     */
    @Select("SELECT p.id, p.title, p.authors, p.publication_year, p.journal, p.parse_status, p.page_count, "
            + "p.metadata_source, p.created_at, "
            + "(SELECT COUNT(*) FROM biz_project_paper pp2 "
            + " JOIN biz_project pr2 ON pr2.id = pp2.project_id AND pr2.deleted = 0 "
            + " WHERE pp2.paper_id = p.id AND pp2.deleted = 0 "
            + " AND (#{userId,jdbcType=BIGINT} IS NULL OR pr2.user_id = #{userId,jdbcType=BIGINT})) AS project_count "
            + "FROM biz_paper p "
            + "WHERE p.deleted = 0 "
            + "AND (#{userId,jdbcType=BIGINT} IS NULL "
            + "     OR p.created_by = #{userId,jdbcType=BIGINT} "
            + "     OR EXISTS (SELECT 1 FROM biz_project_paper pp "
            + "       JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0 "
            + "       WHERE pp.paper_id = p.id AND pp.deleted = 0 "
            + "       AND pr.user_id = #{userId,jdbcType=BIGINT})) "
            + "AND (#{keyword,jdbcType=VARCHAR} IS NULL OR p.title LIKE CONCAT('%', #{keyword,jdbcType=VARCHAR}, '%')) "
            + "ORDER BY p.id DESC")
    IPage<PaperListRow> selectAccessiblePapers(IPage<PaperListRow> page,
                                               @Param("userId") Long userId,
                                               @Param("keyword") String keyword);

    /**
     * 全局对话检索范围：当前用户可访问的全部文献（创建者本人或关联到本人项目）。
     * userId 为空表示管理员不限范围；仅返回未删除且已解析完成的文献实体。
     */
    @Select("SELECT p.* FROM biz_paper p "
            + "WHERE p.deleted = 0 "
            + "AND (#{userId,jdbcType=BIGINT} IS NULL "
            + "     OR p.created_by = #{userId,jdbcType=BIGINT} "
            + "     OR EXISTS (SELECT 1 FROM biz_project_paper pp "
            + "       JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0 "
            + "       WHERE pp.paper_id = p.id AND pp.deleted = 0 "
            + "       AND pr.user_id = #{userId,jdbcType=BIGINT})) "
            + "ORDER BY p.id DESC LIMIT #{limit}")
    java.util.List<Paper> selectAccessiblePaperEntities(@Param("userId") Long userId,
                                                        @Param("limit") int limit);

    /** 当前用户可访问的文献总数，规则与全局文献列表一致 */
    @Select("SELECT COUNT(*) FROM biz_paper p "
            + "WHERE p.deleted = 0 "
            + "AND (#{userId,jdbcType=BIGINT} IS NULL "
            + "     OR p.created_by = #{userId,jdbcType=BIGINT} "
            + "     OR EXISTS (SELECT 1 FROM biz_project_paper pp "
            + "       JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0 "
            + "       WHERE pp.paper_id = p.id AND pp.deleted = 0 "
            + "       AND pr.user_id = #{userId,jdbcType=BIGINT}))")
    long countAccessiblePapers(@Param("userId") Long userId);
}
