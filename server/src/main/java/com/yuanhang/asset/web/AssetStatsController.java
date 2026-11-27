package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.mapper.AssetStatsMapper;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.security.RequirePerm;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@RestController
@RequestMapping("/asset/stats")
public class AssetStatsController {

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "0", "在用", "1", "借出", "2", "维修中", "3", "已报废"
    );

    private final AssetStatsMapper statsMapper;
    private final com.yuanhang.asset.asset.mapper.AssetInfoMapper assetInfoMapper;

    public AssetStatsController(AssetStatsMapper statsMapper,
                                com.yuanhang.asset.asset.mapper.AssetInfoMapper assetInfoMapper) {
        this.statsMapper = statsMapper;
        this.assetInfoMapper = assetInfoMapper;
    }

    @GetMapping("/dashboard")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> dashboard() {
        Map<String, Object> data = new LinkedHashMap<>();

        Map<String, Object> ov = statsMapper.overview();
        BigDecimal monthlyDepre = (BigDecimal) ov.get("monthlyDepre");
        ov.put("yearlyDepre", monthlyDepre.multiply(BigDecimal.valueOf(12)));
        data.put("overview", ov);

        List<Map<String, Object>> statusDist = statsMapper.statusDist();
        statusDist.forEach(m -> m.put("text", STATUS_TEXT.getOrDefault(String.valueOf(m.get("k")), "未知")));
        data.put("statusDist", statusDist);
        data.put("categoryDist", statsMapper.categoryDist());
        data.put("depreTop", statsMapper.depreTop(5));

        data.put("repairMonthly", repairMonthly());
        data.put("reminders", reminders());

        return Result.ok(data);
    }

    /** 近 6 个月维修费用趋势（Java 聚合，避免依赖数据库方言函数） */
    private List<Map<String, Object>> repairMonthly() {
        TreeMap<String, BigDecimal> byMonth = new TreeMap<>();
        LocalDate now = LocalDate.now().withDayOfMonth(1);
        for (int i = 5; i >= 0; i--) {
            LocalDate m = now.minusMonths(i);
            byMonth.put(String.format("%d-%02d", m.getYear(), m.getMonthValue()), BigDecimal.ZERO);
        }
        for (Map<String, Object> row : statsMapper.repairRows()) {
            LocalDate d = LocalDate.parse(String.valueOf(row.get("repairDate")).substring(0, 10));
            String ym = String.format("%d-%02d", d.getYear(), d.getMonthValue());
            if (byMonth.containsKey(ym)) {
                byMonth.merge(ym, (BigDecimal) row.get("cost"), BigDecimal::add);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        byMonth.forEach((k, v) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ym", k);
            item.put("cost", v);
            out.add(item);
        });
        return out;
    }

    private Map<String, Object> reminders() {
        List<Map<String, Object>> overdue = new ArrayList<>();
        for (Map<String, Object> row : statsMapper.borrowRows()) {
            if ("0".equals(String.valueOf(row.get("status"))) && row.get("expectReturn") != null) {
                LocalDateTime expect = LocalDateTime.parse(String.valueOf(row.get("expectReturn")).replace(' ', 'T'));
                if (expect.isBefore(LocalDateTime.now())) {
                    overdue.add(row);
                }
            }
        }
        // G3 保养提醒：区分"已逾期"与"7 日内到期"
        List<Map<String, Object>> maintenanceOverdue = new ArrayList<>();
        List<Map<String, Object>> maintenanceSoon = new ArrayList<>();
        LocalDate today = LocalDate.now();
        LocalDate windowEnd = today.plusDays(7);
        for (Map<String, Object> row : statsMapper.maintenanceDue()) {
            LocalDate due = LocalDate.parse(String.valueOf(row.get("nextMaintenance")).substring(0, 10));
            if (due.isBefore(today)) {
                maintenanceOverdue.add(row);
            } else if (!due.isAfter(windowEnd)) {
                maintenanceSoon.add(row);
            }
        }
        Map<String, Object> reminders = new LinkedHashMap<>();
        reminders.put("overdue", overdue);
        reminders.put("pendingScrapCount", statsMapper.pendingScrapCount());
        reminders.put("maintenanceOverdue", maintenanceOverdue);
        reminders.put("maintenanceSoon", maintenanceSoon);
        return reminders;
    }

    /** N2 资产增减表：本期（默认当月）新增 / 报废 / 调拨 / 维修完结汇总 */
    @GetMapping("/movement")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> movement(@RequestParam(required = false) String month) {
        String ym = (month == null || month.isBlank())
                ? String.format("%d-%02d", LocalDate.now().getYear(), LocalDate.now().getMonthValue())
                : month;
        LocalDate start = LocalDate.parse(ym + "-01");
        LocalDate end = start.plusMonths(1);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", ym);
        out.put("added", assetInfoMapper.countCreatedBetween(start.toString(), end.toString()));
        out.put("scrapped", statsMapper.scrapApprovedBetween(start.toString(), end.toString()));
        out.put("transferred", statsMapper.transferCountBetween(start.toString(), end.toString()));
        out.put("repaired", statsMapper.repairDoneBetween(start.toString(), end.toString()));
        return Result.ok(out);
    }
}
