package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetCheckDetailMapper {

    List<AssetCheckDetail> selectByCheckId(@Param("checkId") Long checkId);

    AssetCheckDetail selectById(@Param("detailId") Long detailId);

    int insertBatch(@Param("details") List<AssetCheckDetail> details);

    /** 单条录入（账外资产盘盈），回填自增主键，remark 一并写入 */
    int insertOne(AssetCheckDetail detail);

    int updateActual(AssetCheckDetail detail);

    int deleteByCheckId(@Param("checkId") Long checkId);
}
