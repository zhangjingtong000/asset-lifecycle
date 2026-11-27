package com.yuanhang.asset.system;

import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import com.yuanhang.asset.security.LoginAttemptService;
import com.yuanhang.asset.security.PasswordUtil;
import com.yuanhang.asset.system.entity.SysMenu;
import com.yuanhang.asset.system.entity.SysUser;
import com.yuanhang.asset.system.mapper.SysMenuMapper;
import com.yuanhang.asset.system.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysMenuMapper menuMapper;
    private final LoginAttemptService loginAttempts;

    public AuthService(SysUserMapper userMapper, SysMenuMapper menuMapper,
                       LoginAttemptService loginAttempts) {
        this.userMapper = userMapper;
        this.menuMapper = menuMapper;
        this.loginAttempts = loginAttempts;
    }

    /**
     * 登录：E5 防爆破——先查锁定，失败累计，达阈值锁定并返回锁定剩余时间；成功即清零。
     * 非锁定态的普通失败仍返回遗留码 401（前端与回归依赖该语义）。
     */
    public Map<String, Object> login(String username, String rawPassword, String clientIp) {
        long locked = loginAttempts.lockedSeconds(clientIp, username);
        if (locked > 0) {
            throw new BizException(ErrorCode.LOGIN_LOCKED,
                    "登录失败次数过多，账号已锁定，请 " + Math.max(1, locked / 60) + " 分钟后再试");
        }
        SysUser user = userMapper.selectByUsername(username);
        if (user == null || !PasswordUtil.verify(rawPassword, user.getPassword())) {
            if (loginAttempts.recordFailure(clientIp, username)) {
                throw new BizException(ErrorCode.LOGIN_LOCKED,
                        "登录失败次数过多，账号已锁定 " + loginAttempts.lockMinutes() + " 分钟");
            }
            throw new BizException(401, "用户名或密码错误");
        }
        loginAttempts.reset(clientIp, username);
        if (!"0".equals(user.getStatus())) {
            throw new BizException(403, "账号已停用");
        }
        return buildProfile(user);
    }

    public Map<String, Object> profile(long uid) {
        SysUser user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        return buildProfile(user);
    }

    /** H3 自助修改密码：校验旧密码后落新散列（口令策略：长度下限 + 新旧不同） */
    public void changePassword(long uid, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isBlank() || newPassword == null || newPassword.isBlank()) {
            throw new BizException(ErrorCode.PARAM_REQUIRED, "旧密码与新密码不能为空");
        }
        if (newPassword.length() < 6) {
            throw new BizException(ErrorCode.PARAM_LENGTH, "新密码至少 6 位");
        }
        if (newPassword.length() > 64) {
            throw new BizException(ErrorCode.PARAM_LENGTH, "新密码长度不能超过 64 位");
        }
        SysUser user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!PasswordUtil.verify(oldPassword, user.getPassword())) {
            throw new BizException(ErrorCode.UNAUTHENTICATED, "旧密码不正确");
        }
        if (oldPassword.equals(newPassword)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "新密码不能与旧密码相同");
        }
        userMapper.updatePassword(uid, PasswordUtil.encode(newPassword));
    }

    private Map<String, Object> buildProfile(SysUser user) {
        List<String> roleKeys = userMapper.selectRoleKeys(user.getId());
        boolean admin = roleKeys.contains("admin");

        List<SysMenu> menus = admin ? menuMapper.selectAll() : menuMapper.selectByUserId(user.getId());
        List<String> perms = admin ? menuMapper.selectAllPerms() : userMapper.selectPerms(user.getId());

        user.setPassword(null);
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("user", user);
        profile.put("roles", roleKeys);
        profile.put("perms", perms);
        profile.put("menus", buildMenuTree(menus));
        return profile;
    }

    public List<Map<String, Object>> buildMenuTree(List<SysMenu> all) {
        Map<Long, List<SysMenu>> byParent = new LinkedHashMap<>();
        for (SysMenu m : all) {
            byParent.computeIfAbsent(m.getParentId() == null ? 0L : m.getParentId(), k -> new ArrayList<>()).add(m);
        }
        return childrenOf(0L, byParent);
    }

    private List<Map<String, Object>> childrenOf(long parentId, Map<Long, List<SysMenu>> byParent) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (SysMenu m : byParent.getOrDefault(parentId, List.of())) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", m.getId());
            node.put("menuName", m.getMenuName());
            node.put("path", m.getPath());
            node.put("perms", m.getPerms());
            node.put("menuType", m.getMenuType());
            List<Map<String, Object>> children = childrenOf(m.getId(), byParent);
            if (!children.isEmpty()) {
                node.put("children", children);
            }
            nodes.add(node);
        }
        return nodes;
    }
}
