package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetAttachment;
import com.yuanhang.asset.asset.mapper.AssetAttachmentMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.security.RequirePerm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * G4 资产附件：购置发票 / 现场照片上传与下载。
 * 文件落盘 ./data/uploads/{assetId}/，DB 只存元数据。
 */
@RestController
@RequestMapping("/asset/attachment")
public class AssetAttachmentController {

    private static final Set<String> ALLOWED_EXT = Set.of("pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp", "zip");
    private static final long MAX_SIZE = 10 * 1024 * 1024;

    private final AssetAttachmentMapper attachmentMapper;
    private final AssetInfoMapper assetInfoMapper;

    public AssetAttachmentController(AssetAttachmentMapper attachmentMapper, AssetInfoMapper assetInfoMapper) {
        this.attachmentMapper = attachmentMapper;
        this.assetInfoMapper = assetInfoMapper;
    }

    @GetMapping("/list/{assetId}")
    @RequirePerm("asset:info:list")
    public Result<List<AssetAttachment>> list(@PathVariable Long assetId) {
        return Result.ok(attachmentMapper.selectByAsset(assetId));
    }

    @PostMapping("/upload/{assetId}")
    @RequirePerm("asset:info:edit")
    public Result<AssetAttachment> upload(@PathVariable Long assetId,
                                          @RequestParam("file") MultipartFile file,
                                          HttpServletRequest request) throws IOException {
        if (assetInfoMapper.selectById(assetId) == null) {
            throw new BizException(404, "资产不存在");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择文件");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BizException(400, "文件不能超过 10MB");
        }
        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String ext = original.contains(".")
                ? original.substring(original.lastIndexOf('.') + 1).toLowerCase() : "";
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BizException(400, "仅支持图片 / PDF / ZIP 附件");
        }

        Path dir = Paths.get("./data/uploads", String.valueOf(assetId));
        Files.createDirectories(dir);
        String stored = System.currentTimeMillis() + "." + ext;
        Path target = dir.resolve(stored);
        try (var in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }

        AssetAttachment att = new AssetAttachment();
        att.setAssetId(assetId);
        att.setFileName(original);
        att.setFilePath(dir.resolve(stored).toString());
        att.setFileSize(file.getSize());
        att.setUploadBy((String) request.getAttribute("username"));
        attachmentMapper.insert(att);
        return Result.ok(att);
    }

    /** 附件下载 / 预览：任何登录用户还须具备台账读权限 */
    @GetMapping("/{id}/download")
    @RequirePerm("asset:info:list")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        AssetAttachment att = attachmentMapper.selectById(id);
        if (att == null) {
            throw new BizException(404, "附件不存在");
        }
        Path path = Paths.get(att.getFilePath());
        if (!Files.exists(path)) {
            throw new BizException(404, "附件文件已丢失");
        }
        String mime = URLConnection.guessContentTypeFromName(att.getFileName());
        if (mime == null) {
            mime = "application/octet-stream";
        }
        response.setContentType(mime);
        response.setHeader("Content-Disposition", "attachment; filename*="
                + URLEncoder.encode(att.getFileName(), StandardCharsets.UTF_8).replace("+", "%20"));
        Files.copy(path, response.getOutputStream());
        response.getOutputStream().flush();
    }

    @DeleteMapping("/{id}")
    @RequirePerm("asset:info:edit")
    public Result<Void> remove(@PathVariable Long id) throws IOException {
        AssetAttachment att = attachmentMapper.selectById(id);
        if (att == null) {
            throw new BizException(404, "附件不存在");
        }
        Files.deleteIfExists(Paths.get(att.getFilePath()));
        attachmentMapper.deleteById(id);
        return Result.ok();
    }
}
