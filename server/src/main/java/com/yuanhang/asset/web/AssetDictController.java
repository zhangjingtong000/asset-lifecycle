package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.DictItem;
import com.yuanhang.asset.asset.mapper.AssetDictMapper;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.Validate;
import com.yuanhang.asset.security.RequirePerm;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * H1 数据字典：资产分类 / 部门 / 存放地点 统一维护。
 * 字典项被业务数据引用时禁止删除（删除守卫）。
 */
@RestController
@RequestMapping("/asset/dict")
public class AssetDictController {

    private static final Set<String> TYPES = Set.of("category", "dept", "location");

    private final AssetDictMapper dictMapper;
    private final com.yuanhang.asset.asset.mapper.AssetInfoMapper assetInfoMapper;

    public AssetDictController(AssetDictMapper dictMapper,
                               com.yuanhang.asset.asset.mapper.AssetInfoMapper assetInfoMapper) {
        this.dictMapper = dictMapper;
        this.assetInfoMapper = assetInfoMapper;
    }

    @GetMapping("/{type}")
    @RequirePerm("asset:info:list")
    public Result<List<DictItem>> list(@PathVariable String type) {
        return Result.ok(dictMapper.selectByType(mustType(type)));
    }

    @PostMapping("/{type}")
    @RequirePerm("asset:info:edit")
    public Result<Void> add(@PathVariable String type, @RequestBody DictItem body) {
        String dictType = mustType(type);
        String name = Validate.required(body.getItemName(), "名称");
        Validate.maxLength(name, 100, "名称");
        if (dictMapper.selectByTypeAndName(dictType, name) != null) {
            throw new BizException(ErrorCode.DUPLICATE, "该条目已存在: " + name);
        }
        body.setDictType(dictType);
        body.setItemName(name);
        dictMapper.insert(body);
        return Result.ok();
    }

    @PutMapping("/{type}")
    @RequirePerm("asset:info:edit")
    public Result<Void> edit(@PathVariable String type, @RequestBody DictItem body) {
        if (body.getId() == null) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少条目 ID");
        }
        DictItem exists = dictMapper.selectById(body.getId());
        if (exists == null || !exists.getDictType().equals(mustType(type))) {
            throw new BizException(ErrorCode.NOT_FOUND, "条目不存在");
        }
        String name = Validate.required(body.getItemName(), "名称");
        Validate.maxLength(name, 100, "名称");
        // 分类/地点以名称被台账引用，改名即断链——引用中禁止改名（部门按 id 引用，可改名）
        if ("category".equals(exists.getDictType()) && !name.equals(exists.getItemName())
                && dictMapper.countAssetByCategory(exists.getItemName()) > 0) {
            throw new BizException(400, "分类「" + exists.getItemName() + "」已被台账引用，不能改名；请先调整相关资产");
        }
        if ("location".equals(exists.getDictType()) && !name.equals(exists.getItemName())
                && assetInfoMapper.countByLocation(exists.getItemName()) > 0) {
            throw new BizException(400, "地点「" + exists.getItemName() + "」已被台账引用，不能改名；请先调整相关资产");
        }
        exists.setItemName(name);
        exists.setRemark(body.getRemark());
        dictMapper.update(exists);
        return Result.ok();
    }

    @DeleteMapping("/{type}/{id}")
    @RequirePerm("asset:info:edit")
    public Result<Void> remove(@PathVariable String type, @PathVariable Long id) {
        DictItem exists = dictMapper.selectById(id);
        if (exists == null || !exists.getDictType().equals(mustType(type))) {
            throw new BizException(ErrorCode.NOT_FOUND, "条目不存在");
        }
        Map<String, Long> refs = usage(exists);
        if (refs.get("count") > 0) {
            throw new BizException(400, "「" + exists.getItemName() + "」正被 " + refs.get("count") + " 项资产使用，不能删除");
        }
        dictMapper.deleteById(id);
        return Result.ok();
    }

    private Map<String, Long> usage(DictItem item) {
        long count = switch (item.getDictType()) {
            case "category" -> dictMapper.countAssetByCategory(item.getItemName());
            case "dept" -> assetInfoMapper.countByDeptId(item.getId());
            case "location" -> assetInfoMapper.countByLocation(item.getItemName());
            default -> 0L;
        };
        return Map.of("count", count);
    }

    private String mustType(String type) {
        if (!TYPES.contains(type)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "未知字典类型: " + type);
        }
        return type;
    }
}
