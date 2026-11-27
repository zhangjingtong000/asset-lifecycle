package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.DictItem;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetDictMapper {

    List<DictItem> selectByType(@Param("dictType") String dictType);

    DictItem selectById(@Param("id") Long id);

    DictItem selectByTypeAndName(@Param("dictType") String dictType, @Param("itemName") String itemName);

    int insert(DictItem item);

    int update(DictItem item);

    int deleteById(@Param("id") Long id);

    /** 引用计数：分类名被 asset_info.category 引用的行数（删除前守卫用） */
    long countAssetByCategory(@Param("itemName") String itemName);
}
