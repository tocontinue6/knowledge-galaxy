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
