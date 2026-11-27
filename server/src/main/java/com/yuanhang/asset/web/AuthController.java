package com.yuanhang.asset.web;

import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.Validate;
import com.yuanhang.asset.security.ClientIp;
import com.yuanhang.asset.security.TokenService;
import com.yuanhang.asset.system.AuthService;
import com.yuanhang.asset.system.entity.SysUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
public class AuthController {

    private final AuthService authService;
    private final TokenService tokenService;

    public AuthController(AuthService authService, TokenService tokenService) {
        this.authService = authService;
        this.tokenService = tokenService;
    }

    @PostMapping("/auth/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String username = Validate.required(body.get("username"), "用户名");
        Validate.maxLength(username, 50, "用户名");
        Validate.required(body.get("password"), "密码");
        Map<String, Object> profile = authService.login(username, body.get("password"), ClientIp.of(request));
        SysUser user = (SysUser) profile.get("user");

        Map<String, Object> data = new HashMap<>();
        data.put("token", tokenService.create(user.getId(), user.getUsername()));
        data.putAll(profile);
        return Result.ok(data);
    }

    @GetMapping("/auth/me")
    public Result<Map<String, Object>> me(HttpServletRequest request) {
        long uid = ((Number) request.getAttribute("uid")).longValue();
        return Result.ok(authService.profile(uid));
    }

    /** H3 自助修改密码（任何登录用户） */
    @PostMapping("/auth/password")
    public Result<Void> changePassword(@RequestBody Map<String, String> body, HttpServletRequest request) {
        long uid = ((Number) request.getAttribute("uid")).longValue();
        authService.changePassword(uid, body.get("oldPassword"), body.get("newPassword"));
        return Result.ok();
    }
}
