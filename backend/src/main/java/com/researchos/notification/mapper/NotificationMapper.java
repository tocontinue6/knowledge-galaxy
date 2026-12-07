package com.researchos.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.notification.Notification;
import org.apache.ibatis.annotations.Mapper;

/**
 * 站内通知 Mapper。
 */
@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {
}
