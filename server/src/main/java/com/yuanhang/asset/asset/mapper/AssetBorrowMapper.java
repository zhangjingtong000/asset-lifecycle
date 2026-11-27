package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetBorrowMapper {

    List<AssetBorrow> selectPage(@Param("keyword") String keyword,
                                 @Param("status") String status,
                                 @Param("offset") int offset,
                                 @Param("size") int size);

    long countPage(@Param("keyword") String keyword, @Param("status") String status);

    AssetBorrow selectById(@Param("borrowId") Long borrowId);

    List<AssetBorrow> selectByAsset(@Param("assetId") Long assetId);

    long count();

    int insert(AssetBorrow borrow);

    int setReturned(@Param("borrowId") Long borrowId);

    int deleteByIds(@Param("ids") List<Long> ids);
}
