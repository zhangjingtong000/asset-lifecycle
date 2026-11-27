package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetAttachment;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetAttachmentMapper {

    List<AssetAttachment> selectByAsset(@Param("assetId") Long assetId);

    AssetAttachment selectById(@Param("id") Long id);

    int insert(AssetAttachment attachment);

    int deleteById(@Param("id") Long id);
}
