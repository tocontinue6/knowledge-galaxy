package com.researchos.retrieval.mapper;

import com.researchos.literature.PaperChunk;
import com.researchos.retrieval.ChunkHit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 检索专用查询。
 * 项目隔离的唯一路径是 biz_project_paper：所有 chunk 查询都必须 JOIN 它并带 project_id，
 * 不允许仅按 paper_id 检索，否则会读到别的项目关联的文献内容。
 */
@Mapper
public interface RetrievalMapper {

    @Select("""
            SELECT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text,
                   MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) AS score
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0
              AND MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) > 0
            ORDER BY score DESC
            LIMIT #{limit}
            """)
    List<ChunkHit> fulltextSearch(@Param("projectId") Long projectId,
                                  @Param("query") String query,
                                  @Param("limit") int limit);

    @Select("""
            SELECT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0
              AND c.chunk_text LIKE CONCAT('%', #{query}, '%')
            ORDER BY c.id
            LIMIT #{limit}
            """)
    List<ChunkHit> likeSearch(@Param("projectId") Long projectId,
                              @Param("query") String query,
                              @Param("limit") int limit);

    @Select("""
            SELECT c.id, c.paper_id, c.page_number, c.section_title, c.chunk_text, c.embedding
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0 AND c.embedding IS NOT NULL
            ORDER BY c.id
            LIMIT #{limit}
            """)
    List<PaperChunk> selectVectors(@Param("projectId") Long projectId, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT c.id, c.paper_id, c.page_number, c.section_title, c.chunk_text
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0
              AND c.id IN
              <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<PaperChunk> selectChunksByIds(@Param("projectId") Long projectId,
                                       @Param("ids") List<Long> ids);

    @Select("""
            SELECT COUNT(*)
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0 AND c.embedding IS NOT NULL
            """)
    long countVectors(@Param("projectId") Long projectId);

    @Select("""
            SELECT c.id, c.paper_id, c.chunk_text
            FROM biz_paper_chunk c
            JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
            WHERE pp.project_id = #{projectId} AND pp.deleted = 0
              AND c.deleted = 0 AND c.paper_id = #{paperId}
            ORDER BY c.chunk_index
            """)
    List<PaperChunk> selectChunksForEmbedding(@Param("projectId") Long projectId,
                                              @Param("paperId") Long paperId);

    /**
     * 独立论文会话（未归属项目）的单篇分块召回：仅允许按会话绑定的论文编号检索，
     * 调用方必须先完成论文访问校验，不用于项目范围检索。
     */
    @Select("""
            SELECT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text,
                   MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) AS score
            FROM biz_paper_chunk c
            WHERE c.paper_id = #{paperId} AND c.deleted = 0
              AND MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) > 0
            ORDER BY score DESC
            LIMIT #{limit}
            """)
    List<ChunkHit> fulltextSearchByPaper(@Param("paperId") Long paperId,
                                         @Param("query") String query,
                                         @Param("limit") int limit);

    @Select("""
            SELECT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text
            FROM biz_paper_chunk c
            WHERE c.paper_id = #{paperId} AND c.deleted = 0
            ORDER BY c.chunk_index
            LIMIT #{limit}
            """)
    List<ChunkHit> selectChunksByPaper(@Param("paperId") Long paperId,
                                       @Param("limit") int limit);

    /**
     * 全局对话检索：当前用户可访问的全部文献分块（创建者本人或关联到本人项目），
     * userId 为空表示管理员不限范围。
     */
    @Select("""
            SELECT DISTINCT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text,
                   MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) AS score
            FROM biz_paper_chunk c
            JOIN biz_paper p ON p.id = c.paper_id AND p.deleted = 0
            WHERE c.deleted = 0
              AND (#{userId,jdbcType=BIGINT} IS NULL
                   OR p.created_by = #{userId,jdbcType=BIGINT}
                   OR EXISTS (SELECT 1 FROM biz_project_paper pp
                       JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0
                       WHERE pp.paper_id = p.id AND pp.deleted = 0
                         AND pr.user_id = #{userId,jdbcType=BIGINT}))
              AND MATCH(c.chunk_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE) > 0
            ORDER BY score DESC
            LIMIT #{limit}
            """)
    List<ChunkHit> fulltextSearchForUser(@Param("userId") Long userId,
                                         @Param("query") String query,
                                         @Param("limit") int limit);

    /** 全局对话检索兜底：按问句词元 LIKE 匹配用户可访问文献的分块 */
    @Select("""
            <script>
            SELECT DISTINCT c.id AS chunk_id, c.paper_id, c.page_number, c.section_title, c.chunk_text
            FROM biz_paper_chunk c
            JOIN biz_paper p ON p.id = c.paper_id AND p.deleted = 0
            WHERE c.deleted = 0
              AND (#{userId,jdbcType=BIGINT} IS NULL
                   OR p.created_by = #{userId,jdbcType=BIGINT}
                   OR EXISTS (SELECT 1 FROM biz_project_paper pp
                       JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0
                       WHERE pp.paper_id = p.id AND pp.deleted = 0
                         AND pr.user_id = #{userId,jdbcType=BIGINT}))
              AND (
                <foreach collection="tokens" item="token" separator=" OR ">
                  c.chunk_text LIKE CONCAT('%', #{token}, '%')
                </foreach>
              )
            ORDER BY c.id DESC
            LIMIT #{limit}
            </script>
            """)
    List<ChunkHit> likeSearchForUser(@Param("userId") Long userId,
                                     @Param("tokens") List<String> tokens,
                                     @Param("limit") int limit);

    @Select("SELECT paper_id FROM biz_project_paper WHERE project_id = #{projectId} AND deleted = 0")
    List<Long> selectPaperIds(@Param("projectId") Long projectId);

    @Select("""
            SELECT COUNT(*) FROM biz_project_paper
            WHERE project_id = #{projectId} AND paper_id = #{paperId} AND deleted = 0
            """)
    long countProjectPaper(@Param("projectId") Long projectId, @Param("paperId") Long paperId);

    @Update("""
            UPDATE biz_paper_chunk SET embedding = #{embedding}, embedding_model = #{model}
            WHERE id = #{id} AND deleted = 0
            """)
    int updateEmbedding(@Param("id") Long id,
                        @Param("embedding") byte[] embedding,
                        @Param("model") String model);
}
