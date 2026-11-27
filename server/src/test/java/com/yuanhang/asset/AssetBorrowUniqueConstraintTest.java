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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A1 回归：数据库层「同一资产至多一条在借」兜底。
 *
 * <p>直接对 H2 执行真实的 {@code schema.sql} + {@code V2__borrow_active_unique.sql}，
 * 验证条件生成列 + 唯一索引的等价部分索引约束，不经过任何应用代码——
 * 这正是"绕过 Service 直接写库"的兜底场景。
 *
 * <p>同时验证不误伤历史：同一资产多条 {@code status='1'}（已归还）必须能共存。
 */
class AssetBorrowUniqueConstraintTest {

    private static Connection conn;

    @BeforeAll
    static void initSchema() throws Exception {
        conn = DriverManager.getConnection(
                "jdbc:h2:mem:borrowuk;MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = conn.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        ScriptUtils.executeSqlScript(conn, new EncodedResource(
                new ClassPathResource("schema.sql"), StandardCharsets.UTF_8));
        ScriptUtils.executeSqlScript(conn, new EncodedResource(
                new ClassPathResource("db/migration/V2__borrow_active_unique.sql"), StandardCharsets.UTF_8));
    }

    @AfterAll
    static void close() throws Exception {
        if (conn != null) {
            conn.close();
        }
    }

    @BeforeEach
    void clean() throws Exception {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("DELETE FROM asset_borrow");
        }
    }

    private void insertBorrow(long assetId, String status) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO asset_borrow(asset_id, user_id, borrow_time, status) "
                        + "VALUES (?, ?, CURRENT_TIMESTAMP, ?)")) {
            ps.setLong(1, assetId);
            ps.setLong(2, 1L);
            ps.setString(3, status);
            ps.executeUpdate();
        }
    }

    private int countActive(long assetId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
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
        insertBorrow(1L, "0");
        SQLException e = assertThrows(SQLException.class, () -> insertBorrow(1L, "0"));
        String msg = e.getMessage() == null ? "" : e.getMessage().toUpperCase();
        assertTrue(msg.contains("UK_BORROW_ACTIVE") || msg.contains("UNIQUE"),
                "拒绝原因应来自唯一约束 uk_borrow_active，实际: " + e.getMessage());
        assertEquals(1, countActive(1L));
    }

    /** 历史多条已归还记录必须能共存（这是 (asset_id, status) 唯一索引会误伤的场景）。 */
    @Test
    void 同一资产多条已归还记录互不冲突() throws Exception {
        insertBorrow(1L, "1");
        insertBorrow(1L, "1");
        insertBorrow(1L, "1");
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM asset_borrow WHERE asset_id = 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(3, rs.getInt(1));
            }
        }
    }

    /** 归还（status 置 1）后该资产可以重新借出，符合状态机。 */
    @Test
    void 归还后同一资产可再次借出() throws Exception {
        insertBorrow(1L, "0");
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE asset_borrow SET status = '1', actual_return = CURRENT_TIMESTAMP "
                    + "WHERE asset_id = 1 AND status = '0'");
        }
        insertBorrow(1L, "0");
        assertEquals(1, countActive(1L));
    }

    /** 生成列自动维护：在借行取 asset_id，已归还行为 NULL。 */
    @Test
    void 生成列随状态自动维护() throws Exception {
        insertBorrow(1L, "0");
        insertBorrow(1L, "1");
        try (PreparedStatement ps = conn.prepareStatement(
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

    /** 不同资产各有一条在借，互不影响。 */
    @Test
    void 不同资产在借互不影响() throws Exception {
        insertBorrow(1L, "0");
        insertBorrow(2L, "0");
        assertEquals(1, countActive(1L));
        assertEquals(1, countActive(2L));
    }
}
