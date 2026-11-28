package com.yuanhang.asset;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 回归：数据库层「同一资产至多一条在借」兜底。
 *
 * <p>两条建库路径都必须具备同一约束，因此每个用例对两个库各跑一遍：
 * <ul>
 *   <li>{@code schema.sql} 最终态——离线建库 / 只导入 schema.sql 的场景（此前缺约束的缺口）；</li>
 *   <li>{@code V1__baseline.sql} + {@code V2__borrow_active_unique.sql}——老库升级路径。</li>
 * </ul>
 *
 * <p>直接对 H2 执行真实脚本，不经过任何应用代码——这正是"绕过 Service 直接写库"的兜底场景。
 * 同时验证不误伤历史：同一资产多条 {@code status='1'}（已归还）必须能共存。
 */
class AssetBorrowUniqueConstraintTest {

    /** schema.sql 最终态（只导 schema.sql 的离线建库） */
    private static Connection conn;
    /** V1 基线 + V2 迁移（老库升级） */
    private static Connection legacyConn;

    @BeforeAll
    static void initSchema() throws Exception {
        conn = newDatabase("borrowuk");
        exec(conn, "schema.sql");

        legacyConn = newDatabase("borrowuk_legacy");
        exec(legacyConn, "db/migration/V1__baseline.sql");
        exec(legacyConn, "db/migration/V2__borrow_active_unique.sql");
    }

    @AfterAll
    static void close() throws Exception {
        if (conn != null) {
            conn.close();
        }
        if (legacyConn != null) {
            legacyConn.close();
        }
    }

    @BeforeEach
    void clean() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            try (Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM asset_borrow");
            }
        }
    }

    private static Connection newDatabase(String name) throws SQLException {
        Connection c = DriverManager.getConnection(
                "jdbc:h2:mem:" + name + ";MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        try (Statement st = c.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        return c;
    }

    private static void exec(Connection c, String resource) throws Exception {
        ScriptUtils.executeSqlScript(c, new EncodedResource(
                new ClassPathResource(resource), StandardCharsets.UTF_8));
    }

    private static void insertBorrow(Connection c, long assetId, String status) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO asset_borrow(asset_id, user_id, borrow_time, status) "
                        + "VALUES (?, ?, CURRENT_TIMESTAMP, ?)")) {
            ps.setLong(1, assetId);
            ps.setLong(2, 1L);
            ps.setString(3, status);
            ps.executeUpdate();
        }
    }

    private static int countActive(Connection c, long assetId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM asset_borrow WHERE asset_id = ? AND status = '0'")) {
            ps.setLong(1, assetId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** 绕过 Service 直接插入第二条在借单：数据库必须拒绝。 */
    @Test
    void 同一资产第二条在借单被数据库拒绝() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            insertBorrow(c, 1L, "0");
            SQLException e = assertThrows(SQLException.class, () -> insertBorrow(c, 1L, "0"));
            String msg = e.getMessage() == null ? "" : e.getMessage().toUpperCase();
            assertTrue(msg.contains("UK_BORROW_ACTIVE") || msg.contains("UNIQUE"),
                    "拒绝原因应来自唯一约束 uk_borrow_active，实际: " + e.getMessage());
            assertEquals(1, countActive(c, 1L));
        }
    }

    /** 历史多条已归还记录必须能共存（这是 (asset_id, status) 唯一索引会误伤的场景）。 */
    @Test
    void 同一资产多条已归还记录互不冲突() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            insertBorrow(c, 1L, "1");
            insertBorrow(c, 1L, "1");
            insertBorrow(c, 1L, "1");
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM asset_borrow WHERE asset_id = 1")) {
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertEquals(3, rs.getInt(1));
                }
            }
        }
    }

    /** 归还（status 置 1）后该资产可以重新借出，符合状态机。 */
    @Test
    void 归还后同一资产可再次借出() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            insertBorrow(c, 1L, "0");
            try (Statement st = c.createStatement()) {
                st.executeUpdate("UPDATE asset_borrow SET status = '1', actual_return = CURRENT_TIMESTAMP "
                        + "WHERE asset_id = 1 AND status = '0'");
            }
            insertBorrow(c, 1L, "0");
            assertEquals(1, countActive(c, 1L));
        }
    }

    /** 生成列自动维护：在借行取 asset_id，已归还行为 NULL。 */
    @Test
    void 生成列随状态自动维护() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            insertBorrow(c, 1L, "0");
            insertBorrow(c, 1L, "1");
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT status, active_asset_id FROM asset_borrow WHERE asset_id = 1 ORDER BY borrow_id")) {
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertEquals("0", rs.getString(1));
                    assertEquals(1L, rs.getLong(2));
                    rs.next();
                    assertEquals("1", rs.getString(1));
                    rs.getLong(2);
                    assertTrue(rs.wasNull(), "已归还行的生成列必须为 NULL");
                }
            }
        }
    }

    /** 不同资产各有一条在借，互不影响。 */
    @Test
    void 不同资产在借互不影响() throws Exception {
        for (Connection c : List.of(conn, legacyConn)) {
            insertBorrow(c, 1L, "0");
            insertBorrow(c, 2L, "0");
            assertEquals(1, countActive(c, 1L));
            assertEquals(1, countActive(c, 2L));
        }
    }
}
