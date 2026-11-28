package com.yuanhang.asset.config;

import com.yuanhang.asset.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 轻量 schema 版本化迁移（自研替代 Flyway，零新增依赖）。
 *
 * <p>机制：
 * <ul>
 *   <li>首次启动由 {@code schema.sql}（spring.sql.init）完成基线建表——保留为"首启基线"；</li>
 *   <li>本 Runner 在业务 Runner（DemoDataRunner）之前执行：确保 {@code schema_version} 表存在，
 *       扫描 {@code classpath:db/migration/V*__*.sql}，按版本序执行未应用的脚本并登记（幂等）；</li>
 *   <li>已应用脚本会校验 SHA-256，内容被改动即失败，避免"改了脚本但库里没改"的漂移；</li>
 *   <li>任一脚本执行失败 → 抛异常中断启动并打印原因（不静默降级）。</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SchemaMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigrationRunner.class);
    private static final String LOCATION = "classpath*:db/migration/V*__*.sql";

    private final DataSource dataSource;

    public SchemaMigrationRunner(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            ensureVersionTable(connection);
            List<Resource> scripts = resolveScripts();
            if (scripts.isEmpty()) {
                log.info("== schema 迁移：未发现迁移脚本，跳过 ==");
                return;
            }
            int applied = 0;
            for (Resource script : scripts) {
                String version = versionOf(script.getFilename());
                String sql = new String(script.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                String checksum = sha256(sql);
                String existing = appliedChecksum(connection, version);
                if (existing != null) {
                    if (!existing.equals(checksum)) {
                        throw new IllegalStateException("迁移脚本 " + script.getFilename()
                                + " 内容已变更（校验和不一致），请新增版本脚本而不是修改历史脚本");
                    }
                    continue;
                }
                log.info("== schema 迁移：应用 {}({}) ==", script.getFilename(), version);
                ScriptUtils.executeSqlScript(connection, new EncodedResource(script, StandardCharsets.UTF_8));
                record(connection, version, script.getFilename(), checksum);
                applied++;
            }
            log.info("== schema 迁移完成：本次应用 {} 个脚本，当前版本 {} ==", applied, currentVersion(connection));
        } catch (Exception e) {
            log.error("== schema 迁移失败，启动中止：{} ==", e.getMessage(), e);
            throw new IllegalStateException("schema 迁移失败（错误码 " + ErrorCode.MIGRATION_FAILED + "）: " + e.getMessage(), e);
        }
    }

    private void ensureVersionTable(Connection connection) throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS schema_version ("
                    + "version VARCHAR(50) PRIMARY KEY, "
                    + "script VARCHAR(200) NOT NULL, "
                    + "checksum VARCHAR(64) NOT NULL, "
                    + "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + "success CHAR(1) DEFAULT '1')");
        }
    }

    private List<Resource> resolveScripts() throws Exception {
        Resource[] found = new PathMatchingResourcePatternResolver().getResources(LOCATION);
        List<Resource> scripts = new ArrayList<>();
        for (Resource r : found) {
            if (r.getFilename() != null) {
                scripts.add(r);
            }
        }
        scripts.sort(Comparator.comparing(r -> versionOf(r.getFilename())));
        return scripts;
    }

    /** V1__baseline.sql → V1；按数字段排序，避免 V10 排在 V2 之前。 */
    private String versionOf(String filename) {
        String name = filename.substring(0, filename.indexOf("__"));
        if (name.length() > 1 && name.charAt(0) == 'V' && Character.isDigit(name.charAt(1))) {
            StringBuilder digits = new StringBuilder();
            for (int i = 1; i < name.length() && Character.isDigit(name.charAt(i)); i++) {
                digits.append(name.charAt(i));
            }
            return digits.toString();
        }
        return name;
    }

    private String appliedChecksum(Connection connection, String version) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT checksum FROM schema_version WHERE version = ?")) {
            ps.setString(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private void record(Connection connection, String version, String script, String checksum) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO schema_version(version, script, checksum) VALUES (?,?,?)")) {
            ps.setString(1, version);
            ps.setString(2, script);
            ps.setString(3, checksum);
            ps.executeUpdate();
        }
    }

    private String currentVersion(Connection connection) throws Exception {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT version FROM schema_version ORDER BY CAST(version AS INT) DESC")) {
            return rs.next() ? rs.getString(1) : "-";
        }
    }

    private String sha256(String content) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
