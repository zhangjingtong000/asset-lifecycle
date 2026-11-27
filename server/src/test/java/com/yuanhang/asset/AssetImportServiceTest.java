package com.yuanhang.asset;

import com.yuanhang.asset.asset.service.AssetImportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A4 回归：批量导入的事务边界。
 *
 * <p>用真实 H2（内存库）+ 真实 MyBatis Mapper + Service 事务代理跑，不是 mock——
 * 只有真事务才会回滚，"整批 0 行"才可验证。
 *
 * <p>两个语义不同的分支：
 * <ul>
 *   <li>写库中途抛异常 → 整批回滚，库里 0 行（不是半批）；</li>
 *   <li>行级校验失败（分类不在基础数据）→ 只记 failRows，其余行照常入库。</li>
 * </ul>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:importtx;MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always"
})
class AssetImportServiceTest {

    private static final String HEADER = "资产编号,资产名称,分类,型号,规格,购置日期,购置价格,使用年限(月),折旧方法,数量,存放位置,备注";

    @Autowired
    private AssetImportService importService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepareCategory() {
        // 行级校验要求分类必须在基础数据中；用例自己的分类，避免依赖演示数据
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM asset_dict WHERE dict_type='category' AND item_name='导入测试分类'",
                Integer.class);
        if (exists != null && exists == 0) {
            jdbc.update("INSERT INTO asset_dict (dict_type, item_name) VALUES ('category','导入测试分类')");
        }
        jdbc.update("DELETE FROM asset_info WHERE asset_code LIKE 'IMP%'");
    }

    private MockMultipartFile csv(String... lines) {
        String content = HEADER + "\n" + String.join("\n", lines) + "\n";
        return new MockMultipartFile("file", "assets.csv", "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
    }

    private int importedRows() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM asset_info WHERE asset_code LIKE 'IMP%'", Integer.class);
        return n == null ? 0 : n;
    }

    /** 沿 cause 链拼接异常信息，用于确认失败发生在写库而不是解析阶段。 */
    private static String messageChain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            if (cur.getMessage() != null) {
                sb.append(cur.getMessage()).append(" | ");
            }
            if (cur.getCause() == cur) {
                break;
            }
        }
        return sb.toString();
    }

    /** 真实启动路径覆盖 A1 的迁移脚本：应用起来后 V2 应已登记，库里存在唯一索引兜底。 */
    @Test
    void 启动迁移应用了借用唯一约束脚本() {
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM schema_version WHERE version = '2'", Integer.class));
    }

    /**
     * 第 1 行正常入库，第 2 行在写库时被数据库拒绝（资产名称 120 字符 > VARCHAR(100)）。
     * 关键断言：第一行也必须消失——整批 0 行，而不是留下"导了一半"的台账。
     */
    @Test
    void 导入中途写库异常_整批回滚_0行入库() throws Exception {
        String tooLongName = "超长名称".repeat(30); // 120 字符，超过 asset_name VARCHAR(100)
        MockMultipartFile file = csv(
                "IMP-TX-001,事务导入资产A,导入测试分类,型号A,规格A,2026-01-01,5000,60,直线,1,A区,备注A",
                "IMP-TX-002," + tooLongName + ",导入测试分类,型号B,规格B,2026-01-01,5000,60,直线,1,A区,备注B");

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> importService.importCsv(file, "tester"));
        assertTrue(messageChain(e).toLowerCase().contains("too long"),
                "异常应来自写库（字段超长），实际: " + messageChain(e));
        assertEquals(0, importedRows(), "中途写库异常必须整批回滚，不允许半批入库");
    }

    /** 行级校验失败不吃掉整批：坏行记 failRows，好行照常入库。 */
    @Test
    void 行级校验失败_只记失败行_其余行照常入库() throws Exception {
        MockMultipartFile file = csv(
                "IMP-TX-101,行级资产A,导入测试分类,型号A,规格A,2026-01-01,5000,60,直线,1,A区,",
                "IMP-TX-102,行级资产B,不存在的分类,型号B,规格B,2026-01-01,5000,60,直线,1,A区,",
                "IMP-TX-103,行级资产C,导入测试分类,型号C,规格C,2026-01-01,5000,60,双倍,2,A区,");

        Map<String, Object> out = importService.importCsv(file, "tester");

        assertEquals(3, out.get("success"), "两行各 1 台 + 1 行拆 2 台 = 3 台成功");
        assertEquals(1, out.get("failed"));
        assertEquals(3, importedRows());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM asset_info WHERE asset_code='IMP-TX-103-02'", Integer.class));
    }
}
