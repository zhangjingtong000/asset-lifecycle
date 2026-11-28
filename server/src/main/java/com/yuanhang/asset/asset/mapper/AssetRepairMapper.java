package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetRepair;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.math.BigDecimal;

public interface AssetRepairMapper {

    List<AssetRepair> selectPage(@Param("keyword") String keyword,
                                 @Param("status") String status,
                                 @Param("offset") int offset,
                                 @Param("size") int size);

    long countPage(@Param("keyword") String keyword, @Param("status") String status);

    AssetRepair selectById(@Param("repairId") Long repairId);

    List<AssetRepair> selectByAsset(@Param("assetId") Long assetId);

    long count();

    int insert(AssetRepair repair);

    int setCompleted(@Param("repairId") Long repairId, @Param("result") String result,
                     @Param("nextMaintenance") String nextMaintenance,
                     @Param("responseHours") BigDecimal responseHours,
                     @Param("repairHours") BigDecimal repairHours);

    int setDispatched(AssetRepair repair);

    int deleteByIds(@Param("ids") List<Long> ids);
}
