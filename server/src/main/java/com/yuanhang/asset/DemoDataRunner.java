package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetRepair;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.DictItem;
import com.yuanhang.asset.asset.mapper.AssetBorrowMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetDictMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetRepairMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
import com.yuanhang.asset.asset.service.DepreService;
import com.yuanhang.asset.common.ai.AiAskService;
import com.yuanhang.asset.common.ai.AiQaCache;
import com.yuanhang.asset.common.ai.mapper.AiQaCacheMapper;
import com.yuanhang.asset.security.PasswordUtil;
import com.yuanhang.asset.system.entity.Notice;
import com.yuanhang.asset.system.entity.SysMenu;
import com.yuanhang.asset.system.entity.SysRole;
import com.yuanhang.asset.system.entity.SysUser;
import com.yuanhang.asset.system.mapper.NoticeMapper;
import com.yuanhang.asset.system.mapper.SysMenuMapper;
import com.yuanhang.asset.system.mapper.SysRoleMapper;
import com.yuanhang.asset.system.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 首次启动注入演示数据。规则：用户密码一律经 PasswordUtil 散列后写入，
 * 禁止裸 SQL 插入密码（盐值随机，SQL 直插的固定散列无法通过校验）。
 */
@Component
public class DemoDataRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataRunner.class);

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final NoticeMapper noticeMapper;
    private final AssetInfoMapper assetInfoMapper;
    private final AssetBorrowMapper borrowMapper;
    private final AssetRepairMapper repairMapper;
    private final AssetScrapMapper scrapMapper;
    private final AssetCheckMapper checkMapper;
    private final AssetCheckDetailMapper checkDetailMapper;
    private final AssetDictMapper dictMapper;
    private final AiQaCacheMapper aiQaCacheMapper;

    public DemoDataRunner(SysUserMapper userMapper, SysRoleMapper roleMapper, SysMenuMapper menuMapper,
                          NoticeMapper noticeMapper, AssetInfoMapper assetInfoMapper,
                          AssetBorrowMapper borrowMapper, AssetRepairMapper repairMapper,
                          AssetScrapMapper scrapMapper, AssetCheckMapper checkMapper,
                          AssetCheckDetailMapper checkDetailMapper, AssetDictMapper dictMapper,
                          AiQaCacheMapper aiQaCacheMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
        this.noticeMapper = noticeMapper;
        this.assetInfoMapper = assetInfoMapper;
        this.borrowMapper = borrowMapper;
        this.repairMapper = repairMapper;
        this.scrapMapper = scrapMapper;
        this.checkMapper = checkMapper;
        this.checkDetailMapper = checkDetailMapper;
        this.dictMapper = dictMapper;
        this.aiQaCacheMapper = aiQaCacheMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userMapper.count() > 0) {
            // 防御性 AI 层：既有库幂等补种（权限键 + 演示问答缓存），不触碰既有演示数据
            ensureAiAskPerm();
            seedAiQaCacheIfEmpty();
            return;
        }

        insertDicts();
        insertRoles();
        insertMenus();
        insertUsers();
        bindRoleMenus();
        insertNotices();
        insertAssets();
        insertFlows();
        insertChecks();
        ensureAiAskPerm();
        seedAiQaCacheIfEmpty();

        log.info("== 演示数据已注入：admin/admin123（管理员），zhangsan/123456、lisi/123456（普通用户） ==");
    }

    /** 智能查询权限键：按钮级权限行 + 授予全部演示角色（防御位人人可演示），幂等 */
    private void ensureAiAskPerm() {
        if (menuMapper.selectAllPerms().contains("ai:ask")) {
            return;
        }
        button(119L, 1L, "智能查询", "ai:ask");
        roleMapper.insertRoleMenu(1L, 119L);
        roleMapper.insertRoleMenu(2L, 119L);
        roleMapper.insertRoleMenu(3L, 119L);
    }

    /** 出厂预置 8 条演示问答写入 ai_qa_cache（source=ai，覆盖筛选/聚合两形态），仅在缓存为空时注入 */
    private void seedAiQaCacheIfEmpty() {
        if (aiQaCacheMapper.count() > 0) {
            return;
        }
        qa("系统里一共有多少台资产？",
           "{\"intent\":\"stats\",\"keyword\":\"\",\"category\":\"\",\"status\":\"\"}",
           "统计结果：共 12 台资产，其中在用 10 台、借出 1 台、维修中 1 台、已报废 0 台。");
        qa("维修中的设备有哪些？",
           "{\"intent\":\"list\",\"keyword\":\"\",\"category\":\"\",\"status\":\"2\"}",
           "查询到 1 台维修中的资产：惠普激光打印机（ZC-2024-003）。");
        qa("借出去了哪些资产？",
           "{\"intent\":\"list\",\"keyword\":\"\",\"category\":\"\",\"status\":\"1\"}",
           "查询到 1 台借出资产：ThinkPad T14 笔记本（ZC-2024-001）。");
        qa("电子设备类有多少资产？",
           "{\"intent\":\"stats\",\"keyword\":\"\",\"category\":\"电子设备\",\"status\":\"\"}",
           "电子设备类共 6 台资产。");
        qa("办公设备有哪些？",
           "{\"intent\":\"list\",\"keyword\":\"\",\"category\":\"办公设备\",\"status\":\"\"}",
           "查询到 3 台办公设备：惠普激光打印机、空调柜机、碎纸机。");
        qa("服务器的情况怎么样？",
           "{\"intent\":\"list\",\"keyword\":\"服务器\",\"category\":\"\",\"status\":\"\"}",
           "查询到 1 台与「服务器」相关的资产：联想服务器（ZC-2022-008），存放于信息中心机房。");
        qa("车辆资产有几台？",
           "{\"intent\":\"list\",\"keyword\":\"\",\"category\":\"车辆\",\"status\":\"\"}",
           "车辆类共 1 台资产：丰田凯美瑞公务车（ZC-2022-007）。");
        qa("各分类的资产分布统计一下",
           "{\"intent\":\"stats\",\"keyword\":\"\",\"category\":\"\",\"status\":\"\"}",
           "各分类资产数量：电子设备 6 台、办公设备 3 台、办公家具 1 台、IT 基础设施 1 台、车辆 1 台。");
        log.info("== 智能查询演示问答已注入缓存（8 条，无 key 亦可演示） ==");
    }

    private void qa(String question, String intentJson, String answerSummary) {
        AiQaCache row = new AiQaCache();
        row.setQuestionHash(AiAskService.sha256Hex(AiAskService.normalize(question)));
        row.setQuestionNorm(AiAskService.normalize(question));
        row.setIntentJson(intentJson);
        row.setAnswerSummary(answerSummary);
        row.setSource("ai");
        aiQaCacheMapper.insert(row);
    }

    private void insertRoles() {
        role(1L, "管理员", "admin", "全部权限");
        role(2L, "资产管理员", "asset-keeper", "资产日常业务");
        role(3L, "普通员工", "user", "只读与借用申请");
    }

    private void insertMenus() {
        menu(13L, 0L, "首页", "/dashboard", "", "C", 0);
        // 数据大屏不占导航位：入口唯一为首页右上角「大屏放映」按钮（/screen 路由保留）
        menu(1L, 0L, "资产管理", "/asset", "", "M", 2);
        menu(2L, 1L, "资产台账", "/asset/info", "asset:info:list", "C", 1);
        menu(3L, 1L, "借用管理", "/asset/borrow", "asset:borrow:list", "C", 2);
        menu(4L, 1L, "维修记录", "/asset/repair", "asset:repair:list", "C", 3);
        menu(5L, 1L, "报废管理", "/asset/scrap", "asset:scrap:list", "C", 4);
        menu(6L, 1L, "资产盘点", "/asset/check", "asset:check:list", "C", 5);
        menu(14L, 1L, "折旧汇总报表", "/asset/report", "asset:info:list", "C", 6);
        menu(16L, 1L, "基础数据", "/asset/dict", "asset:info:list", "C", 7);
        menu(7L, 0L, "系统管理", "/system", "", "M", 2);
        menu(8L, 7L, "用户管理", "/system/user", "system:user:list", "C", 1);
        menu(9L, 7L, "角色管理", "/system/role", "system:role:list", "C", 2);
        menu(10L, 7L, "菜单管理", "/system/menu", "system:menu:list", "C", 3);
        menu(17L, 7L, "操作日志", "/system/operlog", "system:operlog:list", "C", 4);
        menu(11L, 0L, "通知公告", "/biz", "", "M", 3);
        menu(12L, 11L, "公告管理", "/biz/notice", "biz:notice:list", "C", 1);
        // 按钮级权限（F 型）：修复——非 admin 角色的写操作靠这些行放行
        button(101L, 2L, "资产新增", "asset:info:add");
        button(102L, 2L, "资产编辑", "asset:info:edit");
        button(103L, 2L, "资产删除", "asset:info:remove");
        button(104L, 3L, "借用登记", "asset:borrow:add");
        button(105L, 3L, "借用归还", "asset:borrow:return");
        button(106L, 3L, "借用删除", "asset:borrow:remove");
        button(107L, 4L, "报修登记", "asset:repair:add");
        button(108L, 4L, "维修派工", "asset:repair:edit");
        button(109L, 4L, "维修完成", "asset:repair:complete");
        button(110L, 4L, "维修删除", "asset:repair:remove");
        button(111L, 5L, "报废申请", "asset:scrap:add");
        button(112L, 5L, "报废删除", "asset:scrap:remove");
        button(113L, 6L, "盘点新增", "asset:check:add");
        button(114L, 6L, "盘点执行", "asset:check:edit");
        button(115L, 6L, "盘点删除", "asset:check:remove");
        button(116L, 12L, "公告新增", "biz:notice:add");
        button(117L, 12L, "公告编辑", "biz:notice:edit");
        button(118L, 12L, "公告删除", "biz:notice:remove");
        // asset:scrap:approve（报废审批）刻意不授给资产管理员：审批权归 admin，保持角色差异
    }

    private void insertUsers() {
        user(1L, "admin", "admin123", "系统管理员");
        user(2L, "zhangsan", "123456", "张三");
        user(3L, "lisi", "123456", "李四");
        roleMapper.insertUserRole(1L, 1L);
        roleMapper.insertUserRole(2L, 2L);
        roleMapper.insertUserRole(3L, 3L);
    }

    private void bindRoleMenus() {
        for (long menuId = 1; menuId <= 17; menuId++) {
            roleMapper.insertRoleMenu(1L, menuId);
        }
        for (long btnId = 101; btnId <= 118; btnId++) {
            roleMapper.insertRoleMenu(1L, btnId);
        }
        roleMapper.insertRoleMenu(2L, 13L);
        for (long menuId = 1; menuId <= 6; menuId++) {
            roleMapper.insertRoleMenu(2L, menuId);
        }
        roleMapper.insertRoleMenu(2L, 14L);
        roleMapper.insertRoleMenu(2L, 16L);
        // 资产管理员的日常写操作（101-115 + 公告 116-118；不含 asset:scrap:approve）
        for (long btnId = 101; btnId <= 115; btnId++) {
            roleMapper.insertRoleMenu(2L, btnId);
        }
        roleMapper.insertRoleMenu(2L, 116L);
        roleMapper.insertRoleMenu(2L, 117L);
        roleMapper.insertRoleMenu(2L, 118L);
        roleMapper.insertRoleMenu(3L, 13L);
        roleMapper.insertRoleMenu(3L, 1L);
        roleMapper.insertRoleMenu(3L, 2L);
        roleMapper.insertRoleMenu(3L, 14L);
        roleMapper.insertRoleMenu(3L, 11L);
        roleMapper.insertRoleMenu(3L, 12L);
    }

    private void insertNotices() {
        notice("系统上线通知", "资产管理演示环境已就绪。", "admin");
        notice("操作规范", "借用资产请及时登记归还。", "admin");
        notice("维护计划", "本周六凌晨进行数据库例行维护。", "zhangsan");
    }

    private void insertAssets() {
        asset("ZC-2024-001", "ThinkPad T14 笔记本", "电子设备", "ThinkPad T14", "i7/32G/1T",
                LocalDate.of(2024, 3, 15), new BigDecimal("8999"), 48, DepreService.METHOD_STRAIGHT,
                1L, "信息中心三楼机房");
        asset("ZC-2024-002", "戴尔 OptiPlex 台式机", "电子设备", "OptiPlex 7010", "i5/16G/512G",
                LocalDate.of(2024, 3, 15), new BigDecimal("5499"), 48, DepreService.METHOD_STRAIGHT,
                2L, "财务部办公室");
        asset("ZC-2024-003", "惠普激光打印机", "办公设备", "HP M429", "黑白激光",
                LocalDate.of(2024, 5, 20), new BigDecimal("2899"), 60, DepreService.METHOD_STRAIGHT,
                1L, "综合办公室");
        asset("ZC-2023-004", "会议平板 65 寸", "电子设备", "MAXHUB V6", "65寸 4K",
                LocalDate.of(2023, 11, 8), new BigDecimal("12999"), 60, DepreService.METHOD_DOUBLE_DECLINING,
                1L, "三楼会议室");
        asset("ZC-2023-005", "办公椅（批量 20 把）", "办公家具", "西昊 M57", "人体工学",
                LocalDate.of(2023, 6, 1), new BigDecimal("24000"), 120, DepreService.METHOD_STRAIGHT,
                3L, "各楼层办公区");
        asset("ZC-2023-006", "网络机柜", "IT 基础设施", "图腾 G36042", "36U",
                LocalDate.of(2023, 4, 18), new BigDecimal("1800"), 120, DepreService.METHOD_STRAIGHT,
                1L, "信息中心机房");
        asset("ZC-2022-007", "丰田凯美瑞公务车", "车辆", "凯美瑞 2.5G", "燃油豪华版",
                LocalDate.of(2022, 9, 1), new BigDecimal("219800"), 120, DepreService.METHOD_DOUBLE_DECLINING,
                3L, "地下车库 B 区");
        asset("ZC-2022-008", "联想服务器", "电子设备", "ThinkSystem SR650", "双路/128G",
                LocalDate.of(2022, 7, 12), new BigDecimal("45800"), 60, DepreService.METHOD_STRAIGHT,
                1L, "信息中心机房");
        asset("ZC-2022-009", "空调柜机", "办公设备", "格力3匹", "定频柜机",
                LocalDate.of(2022, 8, 20), new BigDecimal("7600"), 96, DepreService.METHOD_STRAIGHT,
                2L, "财务部办公室");
        asset("ZC-2024-010", "投影仪", "电子设备", "爱普生 CB-FH52", "1080P",
                LocalDate.of(2024, 9, 1), new BigDecimal("4299"), 60, DepreService.METHOD_DOUBLE_DECLINING,
                1L, "二楼会议室");
        asset("ZC-2025-011", "碎纸机", "办公设备", "得力 9939", "5级保密",
                LocalDate.of(2025, 1, 10), new BigDecimal("1099"), 72, DepreService.METHOD_STRAIGHT,
                3L, "综合办公室");
        asset("ZC-2025-012", "数码相机", "电子设备", "索尼 A7M4", "全画幅微单",
                LocalDate.of(2025, 2, 14), new BigDecimal("15999"), 60, DepreService.METHOD_DOUBLE_DECLINING,
                1L, "宣传科器材柜");
    }

    private void insertFlows() {
        borrow(1L, 1L, 3L, "1", LocalDateTime.now().minusDays(3),
                LocalDateTime.now().plusDays(4), null, "外出项目现场勘测", "0", "zhangsan");
        borrow(2L, 10L, 2L, "1", LocalDateTime.now().minusDays(10),
                LocalDateTime.now().minusDays(2), LocalDateTime.now().minusDays(2),
                "季度汇报会投屏", "1", "lisi");
        repair(1L, 3L, "卡纸频繁且打印有竖线", LocalDate.of(2026, 8, 21),
                new BigDecimal("260"), "惠普授权服务点", "王工", "更换进纸组件和硒鼓", "0", "2",
                LocalDateTime.now().minusHours(20), null);
        repair(2L, 9L, "制冷效果差，疑似缺氟", LocalDate.of(2026, 7, 2),
                new BigDecimal("180"), "格力售后", "李师傅", "加氟并清洗滤网", "1", "1",
                LocalDateTime.now().minusDays(30), LocalDate.now().plusDays(5));
        repair(3L, 11L, "进纸电机异响，启动困难", LocalDate.of(2026, 5, 12),
                new BigDecimal("120"), "得力售后", "赵工", "更换进纸电机组件", "1", "3",
                LocalDateTime.now().minusDays(40), LocalDate.now().minusDays(3));
        scrap(1L, 6L, "机柜门体变形，锁扣损坏无法修复", new BigDecimal("1250"), new BigDecimal("50"),
                LocalDateTime.now().minusDays(5), "0", "admin");
    }

    private void insertChecks() {
        check("2026 年中资产盘点", LocalDate.of(2026, 6, 30), null, 1L,
                12, 10, 1, 1, 0, "1", "admin");
        // 历史盘点单必须有与表头统计一致的明细行（10 正常 + 1 盘亏 + 1 毁损 = 12）
        List<AssetInfo> assets = assetInfoMapper.selectPage("", "", "", 0, 100);
        List<AssetCheckDetail> details = new ArrayList<>();
        int seq = 0;
        for (AssetInfo a : assets) {
            if ("3".equals(a.getStatus())) {
                continue;
            }
            AssetCheckDetail d = new AssetCheckDetail();
            d.setCheckId(1L);
            d.setAssetId(a.getAssetId());
            d.setExpectedStatus(expectedText(a.getStatus()));
            seq++;
            if (seq == 3) {
                d.setActualStatus("缺失");
                d.setResult("盘亏");
                d.setRemark("到期未归还在用设备");
            } else if (seq == 7) {
                d.setActualStatus("毁损");
                d.setResult("毁损");
                d.setRemark("外壳开裂，待报废鉴定");
            } else {
                d.setActualStatus(d.getExpectedStatus());
                d.setResult("正常");
            }
            details.add(d);
        }
        if (!details.isEmpty()) {
            checkDetailMapper.insertBatch(details);
        }
        // N5：历史盘点完成 → 台账回写最近盘点日期
        assetInfoMapper.markChecked(details.stream().map(AssetCheckDetail::getAssetId).toList(), "2026-06-30");
    }

    private String expectedText(String status) {
        return switch (status) {
            case "1" -> "借出";
            case "2" -> "维修中";
            default -> "在用";
        };
    }

    private void user(long id, String username, String rawPassword, String nickname) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUsername(username);
        u.setPassword(PasswordUtil.encode(rawPassword));
        u.setNickname(nickname);
        u.setStatus("0");
        userMapper.insert(u);
    }

    private void role(long id, String roleName, String roleKey, String remark) {
        SysRole r = new SysRole();
        r.setId(id);
        r.setRoleName(roleName);
        r.setRoleKey(roleKey);
        r.setStatus("0");
        r.setRemark(remark);
        roleMapper.insert(r);
    }

    private void menu(long id, long parentId, String name, String path, String perms, String type, int order) {
        SysMenu m = new SysMenu();
        m.setId(id);
        m.setParentId(parentId);
        m.setMenuName(name);
        m.setPath(path);
        m.setPerms(perms);
        m.setMenuType(type);
        m.setOrderNum(order);
        menuMapper.insert(m);
    }

    private void button(long id, long parentId, String name, String perms) {
        menu(id, parentId, name, "", perms, "F", 0);
    }

    private void notice(String title, String content, String createBy) {
        Notice n = new Notice();
        n.setTitle(title);
        n.setContent(content);
        n.setStatus("0");
        n.setCreateBy(createBy);
        noticeMapper.insert(n);
    }

    private void asset(String code, String name, String category, String model, String specs,
                       LocalDate purchaseDate, BigDecimal price, int lifeMonths, String method,
                       long departmentId, String location) {
        AssetInfo a = new AssetInfo();
        a.setAssetCode(code);
        a.setAssetName(name);
        a.setCategory(category);
        a.setModel(model);
        a.setSpecs(specs);
        a.setPurchaseDate(purchaseDate);
        a.setPurchasePrice(price);
        a.setUsefulLife(lifeMonths);
        a.setDepreciationMethod(method);
        Map<String, Object> depre = new DepreService().compute(price, lifeMonths, method, purchaseDate);
        a.setMonthlyDepre((BigDecimal) depre.get("monthlyDepre"));
        a.setNetValue((BigDecimal) depre.get("netValue"));
        a.setDepartmentId(departmentId);
        a.setLocation(location);
        a.setStatus("0");
        a.setCreateBy("admin");
        assetInfoMapper.insert(a);
    }

    private void borrow(long id, long assetId, long userId, String type, LocalDateTime borrowTime,
                        LocalDateTime expectReturn, LocalDateTime actualReturn, String purpose,
                        String status, String createBy) {
        AssetBorrow b = new AssetBorrow();
        b.setBorrowId(id);
        b.setAssetId(assetId);
        b.setUserId(userId);
        b.setBorrowType(type);
        b.setBorrowTime(borrowTime);
        b.setExpectReturn(expectReturn);
        b.setActualReturn(actualReturn);
        b.setPurpose(purpose);
        b.setStatus(status);
        b.setCreateBy(createBy);
        borrowMapper.insert(b);
        if ("0".equals(status)) {
            assetInfoMapper.updateStatus(assetId, "1");
        }
    }

    private void repair(long id, long assetId, String faultDesc, LocalDate repairDate,
                        BigDecimal cost, String company, String person, String result, String status,
                        String faultLevel, LocalDateTime dispatchTime, LocalDate nextMaintenance) {
        AssetRepair r = new AssetRepair();
        r.setRepairId(id);
        r.setAssetId(assetId);
        r.setFaultDesc(faultDesc);
        r.setFaultLevel(faultLevel);
        r.setRepairDate(repairDate);
        r.setDispatchTime(dispatchTime);
        r.setCost(cost);
        r.setRepairCompany(company);
        r.setRepairPerson(person);
        r.setResult(result);
        r.setNextMaintenance(nextMaintenance);
        r.setStatus(status);
        r.setCreateBy("admin");
        repairMapper.insert(r);
        if ("0".equals(status)) {
            assetInfoMapper.updateStatus(assetId, "2");
        } else {
            assetInfoMapper.updateStatus(assetId, "0");
        }
    }

    /** H1 种子迁移：分类/部门/存放地点从硬编码迁入数据字典 */
    private void insertDicts() {
        String[] categories = {"电子设备", "办公设备", "IT 基础设施", "办公家具", "车辆"};
        for (int i = 0; i < categories.length; i++) {
            dict("category", categories[i], i);
        }
        String[] depts = {"信息中心", "财务部", "综合管理部"};
        for (int i = 0; i < depts.length; i++) {
            dict("dept", depts[i], i);
        }
        String[] locations = {"信息中心机房", "财务部办公室", "综合办公室", "各楼层办公区",
                "地下车库 B 区", "二楼会议室", "宣传科器材柜"};
        for (int i = 0; i < locations.length; i++) {
            dict("location", locations[i], i);
        }
    }

    private void dict(String type, String name, int sort) {
        DictItem d = new DictItem();
        d.setDictType(type);
        d.setItemName(name);
        d.setSortNum(sort);
        dictMapper.insert(d);
    }

    private void scrap(long id, long assetId, String reason, BigDecimal netAtScrap, BigDecimal scrapValue,
                       LocalDateTime applyTime, String status, String createBy) {
        AssetScrap s = new AssetScrap();
        s.setScrapId(id);
        s.setAssetId(assetId);
        s.setScrapReason(reason);
        s.setNetValueAtScrap(netAtScrap);
        s.setScrapValue(scrapValue);
        s.setApplyTime(applyTime);
        s.setStatus(status);
        s.setCreateBy(createBy);
        scrapMapper.insert(s);
    }

    private void check(String name, LocalDate checkTime, Long departmentId, Long checkerId,
                       int total, int matched, int missing, int damaged, int surplus,
                       String status, String createBy) {
        AssetCheck c = new AssetCheck();
        c.setCheckName(name);
        c.setCheckTime(checkTime);
        c.setDepartmentId(departmentId);
        c.setCheckerId(checkerId);
        c.setTotalCount(total);
        c.setMatchedCount(matched);
        c.setMissingCount(missing);
        c.setDamagedCount(damaged);
        c.setSurplusCount(surplus);
        c.setStatus(status);
        c.setCreateBy(createBy);
        checkMapper.insert(c);
    }
}
