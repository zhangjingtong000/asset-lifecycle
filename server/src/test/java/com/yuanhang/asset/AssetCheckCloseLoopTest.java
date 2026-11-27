package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.service.AssetCheckService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 盘点差异闭环（真实 H2 内存库 + 真实 Mapper + Service 事务代理）。
 *
 * <p>单测校验的是判定与调用，这里校验的是「落库真的发生了」：
 * <ul>
 *   <li>盘盈：账外资产在 asset_info 里补出一条台账记录，编号可追溯到盘点单与实盘编号；</li>
 *   <li>盘亏：台账内资产生成一张 asset_scrap 待审批处置单，原台账记录保留。</li>
 * </ul>
 * 用例用独立分类做范围隔离，不依赖演示数据的条数。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:checkclose;MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always"
})
class AssetCheckCloseLoopTest {

    private static final String CATEGORY = "闭环验证分类";

    @Autowired
    private AssetCheckService checkService;

    @Autowired
    private AssetCheckMapper checkMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM asset_check_detail");
        jdbc.update("DELETE FROM asset_check");
        jdbc.update("DELETE FROM asset_scrap");
        jdbc.update("DELETE FROM asset_info WHERE category = ?", CATEGORY);
        jdbc.update("DELETE FROM asset_info WHERE asset_code LIKE 'PY%'");
    }

    private Long insertAsset(String code, String name) {
        jdbc.update("INSERT INTO asset_info (asset_code, asset_name, category, status, net_value) "
                + "VALUES (?, ?, ?, '0', 0)", code, name, CATEGORY);
        return jdbc.queryForObject("SELECT asset_id FROM asset_info WHERE asset_code = ?", Long.class, code);
    }

    private Long newCheck(String name) {
        AssetCheck check = new AssetCheck();
        check.setCheckName(name);
        check.setCheckTime(LocalDate.now());
        check.setScopeCategory(CATEGORY);
        check.setStatus("0");
        check.setCreateBy("tester");
        checkMapper.insert(check);
        return check.getCheckId();
    }

    private void insertDetail(Long checkId, Long assetId, String actual, String result) {
        jdbc.update("INSERT INTO asset_check_detail (check_id, asset_id, expected_status, actual_status, result) "
                + "VALUES (?, ?, '在用', ?, ?)", checkId, assetId, actual, result);
    }

    @Test
    void 结算后盘盈入账且盘亏生成待审批处置单() {
        Long a1 = insertAsset("CL-1", "闭环资产一");
        Long a2 = insertAsset("CL-2", "闭环资产二");
        Long checkId = newCheck("2026 闭环盘点");

        insertDetail(checkId, a1, "缺失", "盘亏");
        insertDetail(checkId, a2, "正常", "正常");
        // 账外资产：明细里有、台账里没有
        insertDetail(checkId, 990001L, "正常", "正常");

        AssetCheck done = checkService.finish(checkId);

        assertEquals("1", done.getStatus());
        assertEquals(3, done.getTotalCount());
        assertEquals(1, done.getMissingCount());
        assertEquals(1, done.getSurplusCount());

        // 盘盈入账：台账里出现一条可追溯的记录
        Map<String, Object> surplus = jdbc.queryForMap(
                "SELECT asset_code, asset_name, category, status, remark FROM asset_info WHERE asset_code = ?",
                "PY" + checkId + "-990001");
        assertEquals("未分类", surplus.get("category"));
        assertEquals("0", surplus.get("status"));
        assertTrue(String.valueOf(surplus.get("remark")).contains("2026 闭环盘点"),
                "盘盈记录的备注要能追到盘点单");

        // 盘亏处置单：待审批，台账记录不动
        Map<String, Object> scrap = jdbc.queryForMap(
                "SELECT asset_id, scrap_reason, status FROM asset_scrap WHERE asset_id = ?", a1);
        assertEquals("0", scrap.get("status"));
        assertTrue(String.valueOf(scrap.get("scrap_reason")).contains("盘亏"));
        assertEquals("0", jdbc.queryForObject(
                "SELECT status FROM asset_info WHERE asset_id = ?", String.class, a1));

        // 盘点覆盖到的资产回写最近盘点日期
        assertNotNull(jdbc.queryForObject(
                "SELECT last_check_date FROM asset_info WHERE asset_id = ?", LocalDate.class, a2));
    }

    @Test
    void 已有待审批处置单的资产不重复生成() {
        Long a1 = insertAsset("CL-3", "闭环资产三");
        Long checkId = newCheck("2026 闭环盘点二号");
        jdbc.update("INSERT INTO asset_scrap (asset_id, scrap_reason, status) VALUES (?, '历史待审批单', '0')", a1);

        insertDetail(checkId, a1, "毁损", "毁损");

        checkService.finish(checkId);

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM asset_scrap WHERE asset_id = ?", Integer.class, a1);
        assertEquals(1, count, "同一资产不应堆出第二张待审批处置单");
    }
}
