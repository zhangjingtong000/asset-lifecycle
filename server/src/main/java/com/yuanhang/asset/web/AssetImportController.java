package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.service.AssetImportService;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.security.RequirePerm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * N1 资产批量导入入口：只做文件存在性检查与权限，解析 / 校验 / 落库与事务边界都在
 * {@link AssetImportService#importCsv}（Service 方法级 {@code @Transactional}）。
 *
 * <p>A4：事务注解不再放在 web 层——Controller 只负责把 MultipartFile 与操作人转交给 Service，
 * 这样"整批原子"的语义落在业务层，绕开 HTTP 直接调用 Service 也成立。
 */
@RestController
@RequestMapping("/asset/info")
public class AssetImportController {

    private final AssetImportService importService;

    public AssetImportController(AssetImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/import")
    @RequirePerm("asset:info:add")
    public Result<Map<String, Object>> importCsv(@RequestParam("file") MultipartFile file,
                                                 HttpServletRequest request) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择 CSV 文件");
        }
        String operator = (String) request.getAttribute("username");
        return Result.ok(importService.importCsv(file, operator));
    }
}
