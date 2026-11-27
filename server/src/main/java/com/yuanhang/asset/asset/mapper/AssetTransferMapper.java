package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetTransfer;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetTransferMapper {

    List<AssetTransfer> selectByAsset(@Param("assetId") Long assetId);

    int insert(AssetTransfer transfer);
}
