package com.researchos.conversation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.conversation.Message;
import org.apache.ibatis.annotations.Mapper;

/**
 * 会话消息 Mapper。
 */
@Mapper
public interface MessageMapper extends BaseMapper<Message> {
}
