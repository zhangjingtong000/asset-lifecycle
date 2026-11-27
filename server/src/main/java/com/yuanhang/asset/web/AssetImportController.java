package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.DictItem;
import com.yuanhang.asset.asset.mapper.AssetDictMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.service.DepreService;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.security.RequirePerm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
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
 * 表头：资产编号,资产名称,分类,型号,规格,购置日期,购置价格,使用年限(月),折旧方法,数量,存放位置,备注
 * 规则：名称/分类必填且分类须在基础数据中；编号留空自动生成；数量>1 按台拆件（编号追加 -01…）；
 * 单元格内不要使用英文逗号。逐行校验，失败行不打断整体导入。
 *
 * <p>一次请求要写 N 行资产（一张表多行），中途出现未捕获异常时不能留下"导入了一半"的台账，
 * 因此在方法级开启事务；行级业务校验失败仍只记入 failRows，不触发整体回滚。
 */
@RestController
@RequestMapping("/asset/info")
public class AssetImportController {

    private final AssetInfoMapper assetInfoMapper;
    private final AssetDictMapper dictMapper;
    private final DepreService depreService;

    public AssetImportController(AssetInfoMapper assetInfoMapper, AssetDictMapper dictMapper,
                                 DepreService depreService) {
        this.assetInfoMapper = assetInfoMapper;
        this.dictMapper = dictMapper;
        this.depreService = depreService;
    }

    @PostMapping("/import")
    @RequirePerm("asset:info:add")
    @Transactional(rollbackFor = Exception.class)
    public Result<Map<String, Object>> importCsv(@RequestParam("file") MultipartFile file,
                                                 HttpServletRequest request) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择 CSV 文件");
        }
        String operator = (String) request.getAttribute("username");
        List<String> categories = dictMapper.selectByType("category").stream().map(DictItem::getItemName).toList();
        Set<String> existCodes = new HashSet<>();
        assetInfoMapper.selectPage("", "", "", 0, 10000).forEach(a -> existCodes.add(a.getAssetCode()));
        long maxId = assetInfoMapper.maxAssetId() == null ? 0 : assetInfoMapper.maxAssetId();
        String year = String.valueOf(LocalDate.now().getYear());

        List<Map<String, Object>> fails = new ArrayList<>();
        int success = 0;
        int lineNo = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                String text = line.strip();
                if (text.isEmpty() || text.startsWith("资产编号") || text.startsWith("\uFEFF资产编号")) {
                    continue;
                }
                String[] c = text.split(",", -1);
                try {
                    if (c.length < 11) {
                        throw new BizException(400, "列数不足（应为 12 列）");
                    }
                    String name = c[1].strip();
                    String category = c[2].strip();
                    if (name.isEmpty()) {
                        throw new BizException(400, "资产名称不能为空");
                    }
                    if (!categories.contains(category)) {
                        throw new BizException(400, "分类「" + category + "」不在基础数据中");
                    }
                    BigDecimal price;
                    try {
                        price = new BigDecimal(c[6].strip());
                    } catch (Exception e) {
                        throw new BizException(400, "购置价格不是数字: " + c[6]);
                    }
                    if (price.signum() <= 0) {
                        throw new BizException(400, "购置价格必须大于 0");
                    }
                    int life;
                    try {
                        life = Integer.parseInt(c[7].strip());
                    } catch (Exception e) {
                        throw new BizException(400, "使用年限不是整数: " + c[7]);
                    }
                    if (life <= 0) {
                        throw new BizException(400, "使用年限必须大于 0");
                    }
                    String method = switch (c[8].strip()) {
                        case "双倍", "双倍余额递减" -> DepreService.METHOD_DOUBLE_DECLINING;
                        default -> DepreService.METHOD_STRAIGHT;
                    };
                    int qty;
                    try {
                        qty = c[9].isBlank() ? 1 : Integer.parseInt(c[9].strip());
                    } catch (Exception e) {
                        throw new BizException(400, "数量不是整数: " + c[9]);
                    }
                    if (qty < 1 || qty > 99) {
                        throw new BizException(400, "数量须在 1-99 之间");
                    }
                    LocalDate date = c[5].isBlank() ? null : LocalDate.parse(c[5].strip());

                    for (int i = 0; i < qty; i++) {
                        String code = c[0].strip();
                        if (code.isEmpty()) {
                            maxId++;
                            code = String.format("ZC-%s-%03d", year, maxId);
                        } else if (qty > 1) {
                            code = String.format("%s-%02d", code, i + 1);
                        }
                        if (!existCodes.add(code)) {
                            throw new BizException(400, "资产编号已存在: " + code);
                        }
                        AssetInfo a = new AssetInfo();
                        a.setAssetCode(code);
                        a.setAssetName(name);
                        a.setCategory(category);
                        a.setModel(c[3].strip());
                        a.setSpecs(c[4].strip());
                        a.setPurchaseDate(date);
                        a.setPurchasePrice(price);
                        a.setUsefulLife(life);
                        a.setDepreciationMethod(method);
                        Map<String, Object> d = depreService.compute(price, life, method, date);
                        a.setMonthlyDepre((BigDecimal) d.get("monthlyDepre"));
                        a.setNetValue((BigDecimal) d.get("netValue"));
                        a.setLocation(c[10].strip());
                        a.setRemark(c.length > 11 ? c[11].strip() : "");
                        a.setStatus("0");
                        a.setCreateBy(operator);
                        assetInfoMapper.insert(a);
                        success++;
                    }
                } catch (BizException be) {
                    fails.add(Map.of("line", lineNo, "reason", be.getMessage()));
                } catch (Exception e) {
                    fails.add(Map.of("line", lineNo, "reason", "解析失败: " + e.getMessage()));
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", success);
        out.put("failed", fails.size());
        out.put("failRows", fails);
        return Result.ok(out);
    }
}
