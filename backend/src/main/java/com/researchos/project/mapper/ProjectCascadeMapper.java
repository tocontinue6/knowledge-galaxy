package com.researchos.project.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 项目下子资源的级联软删除。
 * 一律写 deleted = 本行 id：唯一索引包含 deleted，写常量会让同一资源多次删除互相冲突。
 * 文献本体不删：paper 可被其他项目共享，只解除关联。
 */
@Mapper
public interface ProjectCascadeMapper {

    @Update("UPDATE biz_file SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeleteFiles(@Param("projectId") Long projectId);

    @Update("UPDATE biz_file_folder SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeleteFolders(@Param("projectId") Long projectId);

    @Update("UPDATE biz_project_paper SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeletePaperLinks(@Param("projectId") Long projectId);

    @Update("UPDATE biz_knowledge_item SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeleteKnowledge(@Param("projectId") Long projectId);

    @Update("UPDATE biz_knowledge_source ks JOIN biz_knowledge_item ki ON ki.id = ks.knowledge_id "
            + "SET ks.deleted = ks.id WHERE ki.project_id = #{projectId} AND ks.deleted = 0")
    int softDeleteKnowledgeSources(@Param("projectId") Long projectId);

    @Update("UPDATE biz_conversation SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeleteConversations(@Param("projectId") Long projectId);

    @Update("UPDATE biz_task SET deleted = id WHERE project_id = #{projectId} AND deleted = 0")
    int softDeleteTasks(@Param("projectId") Long projectId);
}
