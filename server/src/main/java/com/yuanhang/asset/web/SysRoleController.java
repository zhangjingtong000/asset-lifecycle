package com.yuanhang.asset.web;

import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.Validate;
import com.yuanhang.asset.security.RequirePerm;
import com.yuanhang.asset.system.entity.SysRole;
import com.yuanhang.asset.system.mapper.SysRoleMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/system/role")
public class SysRoleController {

    private final SysRoleMapper roleMapper;

    public SysRoleController(SysRoleMapper roleMapper) {
        this.roleMapper = roleMapper;
    }

    @GetMapping("/list")
    @RequirePerm("system:role:list")
    public Result<List<SysRole>> list() {
        return Result.ok(roleMapper.selectAll());
    }

    @PostMapping
    @RequirePerm("system:role:add")
    public Result<Void> add(@RequestBody SysRole role) {
        String roleName = Validate.required(role.getRoleName(), "角色名称");
        String roleKey = Validate.required(role.getRoleKey(), "权限字符");
        Validate.maxLength(roleName, 50, "角色名称");
        Validate.maxLength(roleKey, 50, "权限字符");
        Validate.maxLength(role.getRemark(), 200, "备注");
        role.setRoleName(roleName);
        role.setRoleKey(roleKey);
        if (role.getStatus() == null) {
            role.setStatus("0");
        }
        roleMapper.insert(role);
        return Result.ok();
    }

    @PutMapping
    @RequirePerm("system:role:edit")
    public Result<Void> edit(@RequestBody SysRole role) {
        Validate.required(role.getId(), "角色 ID");
        Validate.maxLength(role.getRoleName(), 50, "角色名称");
        Validate.maxLength(role.getRoleKey(), 50, "权限字符");
        Validate.maxLength(role.getRemark(), 200, "备注");
        roleMapper.update(role);
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("system:role:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        roleMapper.deleteByIds(idList);
        return Result.ok();
    }
}
