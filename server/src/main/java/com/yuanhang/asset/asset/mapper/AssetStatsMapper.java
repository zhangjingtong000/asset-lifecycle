package com.yuanhang.asset.asset.mapper;

import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public interface AssetStatsMapper {

    Map<String, Object> overview();

    List<Map<String, Object>> statusDist();

    List<Map<String, Object>> categoryDist();

    List<Map<String, Object>> depreTop(@Param("limit") int limit);

    List<Map<String, Object>> repairRows();

    List<Map<String, Object>> borrowRows();

    /** G5 超期借用扫描：未归还且登记了预计归还时间的借用单（超期判定在 Java 侧完成，方言中立） */
    List<Map<String, Object>> overdueBorrows();

    long pendingScrapCount();

    /** G3 保养提醒：7 日内到期或已逾期的未完结维修的保养日期 */
    java.util.List<java.util.Map<String, Object>> maintenanceDue();

    /** N2 增减表：本期调拨次数 */
    long transferCountBetween(@Param("start") String start, @Param("end") String end);

    /** N2 增减表：本期维修完结次数（按完工时点） */
    long repairDoneBetween(@Param("start") String start, @Param("end") String end);

    /** N2 增减表：本期报废批准数（按审批时点） */
    long scrapApprovedBetween(@Param("start") String start, @Param("end") String end);
}
