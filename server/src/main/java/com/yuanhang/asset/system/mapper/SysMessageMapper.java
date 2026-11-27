package com.yuanhang.asset.system.mapper;

import com.yuanhang.asset.system.entity.SysMessage;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SysMessageMapper {

    void insert(SysMessage message);

    List<SysMessage> selectByReceiver(@Param("receiver") String receiver,
                                      @Param("unreadOnly") boolean unreadOnly,
                                      @Param("offset") int offset,
                                      @Param("size") int size);

    long countByReceiver(@Param("receiver") String receiver,
                         @Param("unreadOnly") boolean unreadOnly);

    int markRead(@Param("receiver") String receiver, @Param("ids") List<Long> ids);

    int markAllRead(@Param("receiver") String receiver);

    /** 去重：同一接收人 + 业务类型 + 业务 ID 是否已存在未读消息。 */
    long existsUnread(@Param("receiver") String receiver,
                      @Param("bizType") String bizType,
                      @Param("bizId") Long bizId);
}
