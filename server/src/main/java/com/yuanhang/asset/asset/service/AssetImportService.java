package com.yuanhang.asset.asset.service;

import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.DictItem;
import com.yuanhang.asset.asset.mapper.AssetDictMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.common.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * N1 资产批量导入（CSV 模板）。
 *
 * <p>表头：资产编号,资产名称,分类,型号,规格,购置日期,购置价格,使用年限(月),折旧方法,数量,存放位置,备注。
 * 规则：名称/分类必填且分类须在基础数据中；编号留空自动生成；数量 &gt; 1 按台拆件（编号追加 -01…）；
 * 单元格内不要使用英文逗号。
 *
 * <p><b>事务边界（A4）</b>：一次请求写 N 行资产，事务必须开在 Service 方法上而不是 Controller。
 * 这里把错误分成两类，语义不同，不能混在一起 catch：
 * <ul>
 *   <li><b>行级校验失败</b>（列数/必填/分类/数字格式/编号重复）：只记入 {@code failRows}，
 *       其余行照常入库，不触发回滚；</li>
 *   <li><b>写库失败</b>（约束冲突、字段超长、连接中断等数据访问异常）：<b>不</b>被吞成 failRow，
 *       直接向上抛，由 {@code @Transactional(rollbackFor = Exception.class)} 把整批已写入的行回滚掉，
 *       避免留下"导了一半"的台账。</li>
 * </ul>
 *
 * <p>行内（数量 &gt; 1 拆台）也保持原子：先把整行的资产编号全部预分配并查重，通过后再逐台写入，
 * 不会出现"一行 3 台只写进 2 台"。
 */
@Service
public class AssetImportService {

    /** 与 DepreService 的方法常量对应，CSV 里按中文别名映射。 */
    private static final String HEADER_PREFIX = "资产编号";

    private final AssetInfoMapper assetInfoMapper;
    private final AssetDictMapper dictMapper;
    private final DepreService depreService;

    public AssetImportService(AssetInfoMapper assetInfoMapper, AssetDictMapper dictMapper,
                              DepreService depreService) {
        this.assetInfoMapper = assetInfoMapper;
        this.dictMapper = dictMapper;
        this.depreService = depreService;
    }

    /**
     * 批量导入。整批一个事务：未捕获异常 → 整批回滚；行级校验失败 → 只记 failRows。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importCsv(MultipartFile file, String operator) throws IOException {
        List<String> categories = dictMapper.selectByType("category").stream()
                .map(DictItem::getItemName).toList();
        Set<String> existCodes = new HashSet<>();
        assetInfoMapper.selectPage("", "", "", 0, 10000).forEach(a -> existCodes.add(a.getAssetCode()));
        CodeAllocator codes = new CodeAllocator(assetInfoMapper.maxAssetId(), String.valueOf(LocalDate.now().getYear()));

        List<Map<String, Object>> fails = new ArrayList<>();
        int success = 0;
        int lineNo = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                String text = line.strip();
                if (text.isEmpty() || text.startsWith(HEADER_PREFIX) || text.startsWith("\uFEFF" + HEADER_PREFIX)) {
                    continue;
                }
                // ① 解析 + 行级校验：异常只影响本行
                ImportRow row;
                try {
                    row = parseRow(text, categories);
                } catch (BizException be) {
                    fails.add(fail(lineNo, be.getMessage()));
                    continue;
                } catch (Exception e) {
                    fails.add(fail(lineNo, "解析失败: " + e.getMessage()));
                    continue;
                }
                // ② 编号预分配与查重：整行要么全成功要么全不写
                List<String> rowCodes;
                try {
                    rowCodes = codes.allocate(row.rawCode, row.qty, existCodes);
                } catch (BizException be) {
                    fails.add(fail(lineNo, be.getMessage()));
                    continue;
                }
                // ③ 写库：数据访问异常故意不在这里 catch，向上抛给事务做整批回滚
                for (String code : rowCodes) {
                    assetInfoMapper.insert(toAsset(row, code, operator));
                    success++;
                }
                existCodes.addAll(rowCodes);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", success);
        out.put("failed", fails.size());
        out.put("failRows", fails);
        return out;
    }

    private static Map<String, Object> fail(int lineNo, String reason) {
        return Map.of("line", lineNo, "reason", reason);
    }

    private AssetInfo toAsset(ImportRow row, String code, String operator) {
        AssetInfo a = new AssetInfo();
        a.setAssetCode(code);
        a.setAssetName(row.name);
        a.setCategory(row.category);
        a.setModel(row.model);
        a.setSpecs(row.specs);
        a.setPurchaseDate(row.purchaseDate);
        a.setPurchasePrice(row.price);
        a.setUsefulLife(row.life);
        a.setDepreciationMethod(row.method);
        Map<String, Object> d = depreService.compute(row.price, row.life, row.method, row.purchaseDate);
        a.setMonthlyDepre((BigDecimal) d.get("monthlyDepre"));
        a.setNetValue((BigDecimal) d.get("netValue"));
        a.setLocation(row.location);
        a.setRemark(row.remark);
        a.setStatus("0");
        a.setCreateBy(operator);
        return a;
    }

    /**
     * 单行解析与校验（纯内存，不碰数据库）：失败即抛 {@link BizException}，由调用方记为 failRow。
     */
    private ImportRow parseRow(String text, List<String> categories) {
        String[] c = text.split(",", -1);
        if (c.length < 11) {
            throw new BizException(400, "列数不足（应为 12 列）");
        }
        ImportRow row = new ImportRow();
        row.rawCode = c[0].strip();
        row.name = c[1].strip();
        row.category = c[2].strip();
        row.model = c[3].strip();
        row.specs = c[4].strip();
        row.location = c[10].strip();
        row.remark = c.length > 11 ? c[11].strip() : "";
        if (row.name.isEmpty()) {
            throw new BizException(400, "资产名称不能为空");
        }
        if (!categories.contains(row.category)) {
            throw new BizException(400, "分类「" + row.category + "」不在基础数据中");
        }
        try {
            row.price = new BigDecimal(c[6].strip());
        } catch (Exception e) {
            throw new BizException(400, "购置价格不是数字: " + c[6]);
        }
        if (row.price.signum() <= 0) {
            throw new BizException(400, "购置价格必须大于 0");
        }
        try {
            row.life = Integer.parseInt(c[7].strip());
        } catch (Exception e) {
            throw new BizException(400, "使用年限不是整数: " + c[7]);
        }
        if (row.life <= 0) {
            throw new BizException(400, "使用年限必须大于 0");
        }
        row.method = switch (c[8].strip()) {
            case "双倍", "双倍余额递减" -> DepreService.METHOD_DOUBLE_DECLINING;
            default -> DepreService.METHOD_STRAIGHT;
        };
        try {
            row.qty = c[9].isBlank() ? 1 : Integer.parseInt(c[9].strip());
        } catch (Exception e) {
            throw new BizException(400, "数量不是整数: " + c[9]);
        }
        if (row.qty < 1 || row.qty > 99) {
            throw new BizException(400, "数量须在 1-99 之间");
        }
        row.purchaseDate = c[5].isBlank() ? null : LocalDate.parse(c[5].strip());
        return row;
    }

    /** CSV 一行的解析结果（拆台前）。 */
    private static final class ImportRow {
        String rawCode;
        String name;
        String category;
        String model;
        String specs;
        String location;
        String remark;
        LocalDate purchaseDate;
        BigDecimal price;
        int life;
        int qty;
        String method;
    }

    /**
     * 资产编号分配器：留空按 ZC-年-序号 递增生成，指定编号在拆台时追加 -01/-02 后缀。
     * 生成序号必须在整批内连续递增，跨行共享同一个计数器。
     */
    private static final class CodeAllocator {
        private long nextId;
        private final String year;

        private CodeAllocator(Long maxAssetId, String year) {
            this.nextId = maxAssetId == null ? 0 : maxAssetId;
            this.year = year;
        }

        /** 返回整行的编号列表；任一编号重复即整行失败，不占用已生成的序号。 */
        private List<String> allocate(String rawCode, int qty, Set<String> existCodes) {
            List<String> out = new ArrayList<>(qty);
            Set<String> seen = new HashSet<>(qty * 2);
            long cursor = nextId;
            for (int i = 0; i < qty; i++) {
                String code;
                if (rawCode.isEmpty()) {
                    cursor++;
                    code = String.format("ZC-%s-%03d", year, cursor);
                } else if (qty > 1) {
                    code = String.format("%s-%02d", rawCode, i + 1);
                } else {
                    code = rawCode;
                }
                if (existCodes.contains(code) || !seen.add(code)) {
                    throw new BizException(400, "资产编号已存在: " + code);
                }
                out.add(code);
            }
            nextId = cursor;
            return out;
        }
    }
}
