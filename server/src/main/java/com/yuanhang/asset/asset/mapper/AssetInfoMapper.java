package com.yuanhang.asset.asset.mapper;

import com.yuanhang.asset.asset.entity.AssetInfo;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetInfoMapper {

    List<AssetInfo> selectPage(@Param("keyword") String keyword,
                               @Param("category") String category,
                               @Param("status") String status,
                               @Param("offset") int offset,
                               @Param("size") int size);

    long countPage(@Param("keyword") String keyword,
                   @Param("category") String category,
                   @Param("status") String status);

    AssetInfo selectById(@Param("assetId") Long assetId);

    AssetInfo selectByCode(@Param("assetCode") String assetCode);

    /**
     * 扫码/标签展示用：只取展示字段并带出保管人姓名（公开接口，不得扩成 SELECT *）。
     */
    AssetInfo selectLabelByCode(@Param("assetCode") String assetCode);

    long count();

    int insert(AssetInfo asset);

    int update(AssetInfo asset);

    int updateStatus(@Param("assetId") Long assetId, @Param("status") String status);

    /**
     * 条件更新（CAS）：仅当资产当前状态等于 expected 时才改写，返回影响行数。
     * 0 行表示状态已被其他事务改动——调用方必须据此拒绝业务，不能当成功处理。
     */
    int updateStatusIf(@Param("assetId") Long assetId,
                       @Param("status") String status,
                       @Param("expected") String expected);

    int deleteByIds(@Param("ids") List<Long> ids);

    /** 字典删除守卫：引用计数 */
    long countByDeptId(@Param("deptId") Long deptId);

    long countByLocation(@Param("location") String location);

    /** 增减表：本期登记（报废走 asset_scrap.approve_time，见 AssetStatsMapper） */
    long countCreatedBetween(@Param("start") String start, @Param("end") String end);

    /** 导入时的编号自动生成基准 */
    Long maxAssetId();

    /** 盘点完成回写最近盘点日期 */
    int markChecked(@Param("ids") List<Long> ids, @Param("checkDate") String checkDate);

    List<AssetInfo> selectAllActive(@Param("departmentId") Long departmentId,
                                    @Param("category") String category);
}
