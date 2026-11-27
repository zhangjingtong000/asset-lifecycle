package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetScrap;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetScrapMapper {

    List<AssetScrap> selectPage(@Param("keyword") String keyword,
                                @Param("status") String status,
                                @Param("offset") int offset,
                                @Param("size") int size);

    long countPage(@Param("keyword") String keyword, @Param("status") String status);

    AssetScrap selectById(@Param("scrapId") Long scrapId);

    List<AssetScrap> selectByAsset(@Param("assetId") Long assetId);

    long count();

    int insert(AssetScrap scrap);

    int setApproved(@Param("scrapId") Long scrapId, @Param("approverId") Long approverId);

    int deleteByIds(@Param("ids") List<Long> ids);

    /** 待审批报废计数（删除资产守卫用） */
    long countPendingByAsset(@Param("assetId") Long assetId);
}
