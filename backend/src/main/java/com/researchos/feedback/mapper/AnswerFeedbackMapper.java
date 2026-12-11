package com.researchos.feedback.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.feedback.AnswerFeedback;
import org.apache.ibatis.annotations.Mapper;

/**
 * 回答反馈 Mapper：查询显式带 deleted = 0。
 */
@Mapper
public interface AnswerFeedbackMapper extends BaseMapper<AnswerFeedback> {
}
