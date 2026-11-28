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
import java.sql.DatabaseMetaData;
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
                if (coveredByFinalStateSchema(connection, version)) {
                    // 新库/离线库由 schema.sql 直接建成最终态：脚本效果已存在，只登记版本，不重复执行
                    log.info("== schema 迁移：{} 已由 schema.sql 建成最终态，登记版本后跳过 ==", script.getFilename());
                    record(connection, version, script.getFilename(), checksum);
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

    /**
     * 判断脚本要产生的效果是否已由 {@code schema.sql} 的最终态建好。
     *
     * <p>{@code schema.sql} 写的是"基线 + 全部迁移"后的最终态，所以新库（以及只导入过 schema.sql
     * 的离线库）启动时，V2 的 {@code ADD COLUMN active_asset_id} 会因列已存在而中止启动。
     * 这里用 JDBC 元数据确认"条件生成列 + 唯一索引"确实都在，才只登记版本；
     * 只要缺一项就照常执行脚本（旧库仍走正常的迁移路径）。
     */
    private boolean coveredByFinalStateSchema(Connection connection, String version) throws Exception {
        if (!"2".equals(version)) {
            return false;
        }
        String table = actualTableName(connection, "asset_borrow");
        if (table == null) {
            return false;
        }
        return hasColumn(connection, table, "ACTIVE_ASSET_ID")
                && hasUniqueIndexOn(connection, table, "ACTIVE_ASSET_ID");
    }

    /** 元数据里的表名大小写随数据库而异（H2 大写、MySQL 按建表语句），先解析出真实名字。 */
    private String actualTableName(Connection connection, String wanted) throws Exception {
        try (ResultSet rs = connection.getMetaData().getTables(
                connection.getCatalog(), connection.getSchema(), null, new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (name != null && name.equalsIgnoreCase(wanted)) {
                    return name;
                }
            }
        }
        return null;
    }

    private boolean hasColumn(Connection connection, String table, String column) throws Exception {
        try (ResultSet rs = connection.getMetaData().getColumns(
                connection.getCatalog(), connection.getSchema(), table, null)) {
            while (rs.next()) {
                String name = rs.getString("COLUMN_NAME");
                if (name != null && name.equalsIgnoreCase(column)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 唯一性按"索引列里含目标列"判定，不依赖索引名。 */
    private boolean hasUniqueIndexOn(Connection connection, String table, String column) throws Exception {
        try (ResultSet rs = connection.getMetaData().getIndexInfo(
                connection.getCatalog(), connection.getSchema(), table, true, true)) {
            while (rs.next()) {
                String name = rs.getString("COLUMN_NAME");
                if (name != null && name.equalsIgnoreCase(column) && !rs.getBoolean("NON_UNIQUE")) {
                    return true;
                }
            }
        }
        return false;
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
