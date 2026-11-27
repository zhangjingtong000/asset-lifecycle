package com.yuanhang.asset.web;

import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.TableData;
import com.yuanhang.asset.common.Validate;
import com.yuanhang.asset.security.PasswordUtil;
import com.yuanhang.asset.security.RequirePerm;
import com.yuanhang.asset.system.entity.SysUser;
import com.yuanhang.asset.system.mapper.SysUserMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/system/user")
public class SysUserController {

    private final SysUserMapper userMapper;

    public SysUserController(SysUserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @GetMapping("/list")
    @RequirePerm("system:user:list")
    public Result<TableData<SysUser>> list(@RequestParam(defaultValue = "") String keyword,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<SysUser> records = userMapper.selectPage(keyword, offset, size);
        records.forEach(u -> u.setPassword(null));
        return Result.ok(TableData.of(records, userMapper.countPage(keyword)));
    }

    @PostMapping
    @RequirePerm("system:user:add")
    public Result<Void> add(@RequestBody SysUser user) {
        String username = Validate.required(user.getUsername(), "用户名");
        Validate.maxLength(username, 50, "用户名");
        String password = Validate.required(user.getPassword(), "密码");
        Validate.minLength(password, 6, "密码");
        Validate.maxLength(password, 64, "密码");
        Validate.maxLength(user.getNickname(), 50, "昵称");
        if (userMapper.selectByUsername(username) != null) {
            throw new BizException(ErrorCode.DUPLICATE, "用户名已存在");
        }
        user.setUsername(username);
        user.setPassword(PasswordUtil.encode(password));
        if (user.getStatus() == null) {
            user.setStatus("0");
        }
        userMapper.insert(user);
        return Result.ok();
    }

    @PutMapping
    @RequirePerm("system:user:edit")
    public Result<Void> edit(@RequestBody SysUser user) {
        if (user.getId() == null) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少用户 ID");
        }
        Validate.maxLength(user.getNickname(), 50, "昵称");
        userMapper.update(user);
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("system:user:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        userMapper.deleteByIds(idList);
        return Result.ok();
    }

    @PutMapping("/{id}/password")
    @RequirePerm("system:user:resetPwd")
    public Result<Void> resetPwd(@PathVariable Long id, @RequestBody Map<String, String> body) {
        String password = Validate.required(body.get("password"), "密码");
        Validate.minLength(password, 6, "密码");
        Validate.maxLength(password, 64, "密码");
        userMapper.updatePassword(id, PasswordUtil.encode(password));
        return Result.ok();
    }
}
