package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetCheck;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetCheckMapper {

    List<AssetCheck> selectPage(@Param("keyword") String keyword,
                                @Param("offset") int offset,
                                @Param("size") int size);

    long countPage(@Param("keyword") String keyword);

    AssetCheck selectById(@Param("checkId") Long checkId);

    long count();

    int insert(AssetCheck check);

    int update(AssetCheck check);

    int deleteByIds(@Param("ids") List<Long> ids);
}
