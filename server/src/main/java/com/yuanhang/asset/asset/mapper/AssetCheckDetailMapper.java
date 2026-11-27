package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetCheckDetailMapper {

    List<AssetCheckDetail> selectByCheckId(@Param("checkId") Long checkId);

    AssetCheckDetail selectById(@Param("detailId") Long detailId);

    int insertBatch(@Param("details") List<AssetCheckDetail> details);

    int updateActual(AssetCheckDetail detail);

    int deleteByCheckId(@Param("checkId") Long checkId);
}
