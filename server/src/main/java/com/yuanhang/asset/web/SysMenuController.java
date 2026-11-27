package com.yuanhang.asset.web;

import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.security.RequirePerm;
import com.yuanhang.asset.system.AuthService;
import com.yuanhang.asset.system.mapper.SysMenuMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/system/menu")
public class SysMenuController {

    private final SysMenuMapper menuMapper;
    private final AuthService authService;

    public SysMenuController(SysMenuMapper menuMapper, AuthService authService) {
        this.menuMapper = menuMapper;
        this.authService = authService;
    }

    @GetMapping("/list")
    @RequirePerm("system:menu:list")
    public Result<List<Map<String, Object>>> list() {
        return Result.ok(authService.buildMenuTree(menuMapper.selectAll()));
    }
}
