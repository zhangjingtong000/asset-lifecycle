package com.yuanhang.asset.common.ai.mapper;

import com.yuanhang.asset.common.ai.AiQaCache;
import org.apache.ibatis.annotations.Param;

public interface AiQaCacheMapper {

    AiQaCache selectByHash(@Param("questionHash") String questionHash);

    long count();

    int insert(AiQaCache row);
}
