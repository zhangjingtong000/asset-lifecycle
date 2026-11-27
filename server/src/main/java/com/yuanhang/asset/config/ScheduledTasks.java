package com.yuanhang.asset.config;

import com.yuanhang.asset.asset.mapper.AssetStatsMapper;
import com.yuanhang.asset.system.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * G5 定时任务：超期借用扫描 + 保养到期提醒，命中后写站内信（G6）。
 *
 * <p>只做"读取 + 幂等写通知"，不改动业务单据，因此可安全重复执行；
 * 间隔与首跑延迟可通过 {@code app.schedule.*} 配置（默认每小时一次）。
 * 每个子任务独立 try/catch，单点异常不影响其余扫描。
 */
@Component
public class ScheduledTasks {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTasks.class);

    private final AssetStatsMapper statsMapper;
    private final NotificationService notificationService;

    @Value("${app.schedule.alert-receiver:admin}")
    private String alertReceiver;

    @Value("${app.schedule.maintenance-ahead-days:7}")
    private int maintenanceAheadDays;

    public ScheduledTasks(AssetStatsMapper statsMapper, NotificationService notificationService) {
        this.statsMapper = statsMapper;
        this.notificationService = notificationService;
    }

    @Scheduled(initialDelayString = "${app.schedule.initial-delay-ms:60000}",
            fixedDelayString = "${app.schedule.scan-interval-ms:3600000}")
    public void scan() {
        log.info("[定时任务] 开始扫描：超期借用 / 保养到期");
        try {
            int overdue = scanOverdueBorrows();
            int maintenance = scanMaintenanceDue();
            log.info("[定时任务] 扫描完成：超期借用 {} 条，保养到期 {} 条", overdue, maintenance);
        } catch (Exception e) {
            log.warn("[定时任务] 扫描异常（不影响服务）: {}", e.getMessage());
        }
    }

    private int scanOverdueBorrows() {
        int count = 0;
        try {
            List<Map<String, Object>> rows = statsMapper.overdueBorrows();
            LocalDateTime now = LocalDateTime.now();
            for (Map<String, Object> row : rows) {
                LocalDateTime expect = parseDateTime(row.get("expectReturn"));
                if (expect == null || !expect.isBefore(now)) {
                    continue;
                }
                Long borrowId = asLong(row.get("borrowId"));
                String assetName = String.valueOf(row.getOrDefault("assetName", "资产"));
                String msg = "「" + assetName + "」预计归还 " + expect.toLocalDate()
                        + " 仍未归还，已超期，请及时催还。";
                notificationService.pushOnce(alertReceiver, "借用超期提醒", msg, "warn", "borrow", borrowId);
                String borrower = row.get("borrower") == null ? null : String.valueOf(row.get("borrower"));
                notificationService.pushOnce(borrower, "您的借用已超期", msg, "warn", "borrow", borrowId);
                count++;
            }
        } catch (Exception e) {
            log.warn("[定时任务] 超期借用扫描失败: {}", e.getMessage());
        }
        return count;
    }

    private int scanMaintenanceDue() {
        int count = 0;
        try {
            List<Map<String, Object>> rows = statsMapper.maintenanceDue();
            LocalDate limit = LocalDate.now().plusDays(maintenanceAheadDays);
            for (Map<String, Object> row : rows) {
                LocalDate due = parseDate(row.get("nextMaintenance"));
                if (due == null || due.isAfter(limit)) {
                    continue;
                }
                Long repairId = asLong(row.get("repairId"));
                String assetName = String.valueOf(row.getOrDefault("assetName", "资产"));
                String msg = "「" + assetName + "」下次保养日期 " + due + " 已临近/到期，请安排保养。";
                notificationService.pushOnce(alertReceiver, "保养到期提醒", msg, "todo", "repair", repairId);
                count++;
            }
        } catch (Exception e) {
            log.warn("[定时任务] 保养到期扫描失败: {}", e.getMessage());
        }
        return count;
    }

    private Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDateTime parseDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime;
        }
        if (value instanceof LocalDate date) {
            return date.atStartOfDay();
        }
        String s = String.valueOf(value).trim().replace('T', ' ');
        if (s.length() < 19 && s.length() >= 10) {
            return parseDate(value).atStartOfDay();
        }
        try {
            return LocalDateTime.parse(s.substring(0, 19).replace(' ', 'T'));
        } catch (Exception e) {
            return null;
        }
    }

    private LocalDate parseDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate date) {
            return date;
        }
        String s = String.valueOf(value).trim();
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return null;
        }
    }
}
