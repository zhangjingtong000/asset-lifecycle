package com.yuanhang.asset.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.io.File;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * F5 健康检查端点（零依赖自研，不引入 actuator）。
 *
 * <p>{@code GET /health} 供负载均衡 / 容器探针探测，返回：
 * <pre>{status, version, time, checks:{db, disk}}</pre>
 * 数据库连通性用 {@code SELECT 1} 实测；磁盘检查数据目录可用空间。
 * 任一子项 DOWN 时整体 DOWN 并返回 HTTP 503，全部 UP 返回 200。
 * 该端点不需要登录（拦截器放行），且不参与限流。
 */
@RestController
public class HealthController {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long START = System.currentTimeMillis();

    private final DataSource dataSource;

    @Value("${app.version:1.0.0}")
    private String version;

    @Value("${app.health.disk-min-free-mb:200}")
    private long diskMinFreeMb;

    public HealthController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> db = checkDb();
        Map<String, Object> disk = checkDisk();
        boolean up = "UP".equals(db.get("status")) && "UP".equals(disk.get("status"));

        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("db", db);
        checks.put("disk", disk);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", up ? "UP" : "DOWN");
        body.put("version", version);
        body.put("time", LocalDateTime.now().format(FMT));
        body.put("checks", checks);
        body.put("uptimeSeconds", (System.currentTimeMillis() - START) / 1000);

        return ResponseEntity.status(up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    private Map<String, Object> checkDb() {
        Map<String, Object> out = new LinkedHashMap<>();
        long begin = System.nanoTime();
        try (Connection connection = dataSource.getConnection()) {
            boolean valid;
            try (Statement statement = connection.createStatement()) {
                statement.execute("SELECT 1");
                valid = true;
            }
            out.put("status", valid ? "UP" : "DOWN");
        } catch (Exception e) {
            out.put("status", "DOWN");
            out.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        out.put("latencyMs", (System.nanoTime() - begin) / 1_000_000);
        return out;
    }

    private Map<String, Object> checkDisk() {
        Map<String, Object> out = new LinkedHashMap<>();
        File dir = new File("./data");
        if (!dir.exists()) {
            dir = new File(".");
        }
        long total = dir.getTotalSpace();
        long usable = dir.getUsableSpace();
        long freeMb = usable / (1024 * 1024);
        boolean up = total > 0 && freeMb >= diskMinFreeMb;
        out.put("status", up ? "UP" : (total <= 0 ? "UNKNOWN" : "DOWN"));
        out.put("path", dir.getAbsolutePath());
        out.put("freeMb", freeMb);
        out.put("totalMb", total / (1024 * 1024));
        out.put("thresholdMb", diskMinFreeMb);
        return out;
    }
}
