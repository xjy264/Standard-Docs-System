package cn.datong.standard.controller;

import cn.datong.standard.common.ApiResponse;
import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.dto.ResetPasswordRequest;
import cn.datong.standard.dto.UserView;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.entity.SysUserPermission;
import cn.datong.standard.entity.SysUserRole;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.mapper.SysUserPermissionMapper;
import cn.datong.standard.mapper.SysUserRoleMapper;
import cn.datong.standard.security.SecurityUtils;
import cn.datong.standard.service.OperationLogService;
import cn.datong.standard.service.OrgAssignmentService;
import cn.datong.standard.service.PasswordPolicy;
import cn.datong.standard.service.PermissionService;
import cn.datong.standard.service.UserAdminService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {
    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysUserPermissionMapper userPermissionMapper;
    private final PermissionService permissionService;
    private final UserAdminService userAdminService;
    private final OrgAssignmentService orgAssignmentService;
    private final PasswordEncoder passwordEncoder;
    private final OperationLogService logService;

    @GetMapping
    public ApiResponse<List<UserView>> list(@RequestParam(required = false) Long deptId,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String realName,
                                            @RequestParam(required = false) String phone) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        return ApiResponse.success(userAdminService.listUserViews(deptId, keyword, realName, phone, currentUser));
    }

    @GetMapping("/{id}")
    public ApiResponse<UserView> detail(@PathVariable Long id) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        return ApiResponse.success(userAdminService.userView(id, currentUser));
    }

    @PostMapping
    @Transactional
    public ApiResponse<SysUser> create(@RequestBody SysUser user) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        orgAssignmentService.requireAssignableDeptForWrite(user.getDeptId());
        user.setUsername(user.getPhone());
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        user.setStatus("ENABLED");
        user.setApprovalStatus("APPROVED");
        user.setIsSuperAdmin(false);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        user.setDeleted(0);
        userMapper.insert(user);
        return ApiResponse.success(user);
    }

    @PutMapping("/{id}")
    @Transactional
    public ApiResponse<SysUser> update(@PathVariable Long id, @RequestBody SysUser user) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        if (user.getDeptId() != null) {
            orgAssignmentService.requireAssignableDeptForWrite(user.getDeptId());
        }
        user.setId(id);
        if (user.getPhone() != null && !user.getPhone().isBlank()) {
            user.setUsername(user.getPhone());
        }
        user.setPassword(null);
        user.setIsSuperAdmin(null);
        user.setStatus(null);
        user.setApprovalStatus(null);
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
        return ApiResponse.success(userMapper.selectById(id));
    }

    @PostMapping("/{id}/disable")
    public ApiResponse<Void> disable(@PathVariable Long id, HttpServletRequest request) {
        setStatus(id, "DISABLED", request);
        return ApiResponse.success();
    }

    @PostMapping("/{id}/enable")
    public ApiResponse<Void> enable(@PathVariable Long id, HttpServletRequest request) {
        setStatus(id, "ENABLED", request);
        return ApiResponse.success();
    }

    @PostMapping("/{id}/reset-password")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @RequestBody(required = false) ResetPasswordRequest body,
                                           @RequestParam(required = false) String password,
                                           HttpServletRequest request) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        String newPassword = body != null && body.password() != null ? body.password() : password;
        String confirmPassword = body == null ? null : body.confirmPassword();
        PasswordPolicy.validate(newPassword, confirmPassword);
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
        logService.operation(currentUser.userId(), "重置密码", "USER", id, "SUCCESS", null, request);
        return ApiResponse.success();
    }

    @PostMapping("/{id}/roles")
    public ApiResponse<Void> assignRoles(@PathVariable Long id, @RequestBody List<Long> roleIds) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, id));
        for (Long roleId : roleIds) {
            SysUserRole row = new SysUserRole();
            row.setUserId(id);
            row.setRoleId(roleId);
            userRoleMapper.insert(row);
        }
        return ApiResponse.success();
    }

    @PostMapping("/{id}/promote-super-admin")
    public ApiResponse<Void> promoteSuperAdmin(@PathVariable Long id, HttpServletRequest request) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        userAdminService.promoteSuperAdmin(id, currentUser);
        logService.operation(currentUser.userId(), "设置超级管理员", "USER", id, "SUCCESS", null, request);
        return ApiResponse.success();
    }

    @PostMapping("/{id}/demote-super-admin")
    public ApiResponse<Void> demoteSuperAdmin(@PathVariable Long id, HttpServletRequest request) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        userAdminService.demoteSuperAdmin(id, currentUser);
        logService.operation(currentUser.userId(), "取消超级管理员", "USER", id, "SUCCESS", null, request);
        return ApiResponse.success();
    }

    @PostMapping("/{id}/permissions")
    public ApiResponse<Void> savePermissions(@PathVariable Long id, @RequestBody List<SysUserPermission> permissions) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        userPermissionMapper.delete(new LambdaQueryWrapper<SysUserPermission>().eq(SysUserPermission::getUserId, id));
        permissions.forEach(item -> {
            item.setUserId(id);
            item.setCreatedBy(currentUser.userId());
            item.setCreatedAt(LocalDateTime.now());
            item.setUpdatedAt(LocalDateTime.now());
            userPermissionMapper.insert(item);
        });
        return ApiResponse.success();
    }

    @GetMapping("/{id}/effective-permissions")
    public ApiResponse<Set<String>> effectivePermissions(@PathVariable Long id) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        requireSuperAdmin(currentUser);
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new cn.datong.standard.common.BusinessException("用户不存在");
        }
        return ApiResponse.success(permissionService.getEffectivePermissions(id, Boolean.TRUE.equals(user.getIsSuperAdmin())));
    }

    private void setStatus(Long id, String status, HttpServletRequest request) {
        CurrentUser currentUser = SecurityUtils.currentUser();
        userAdminService.setStatus(id, status, currentUser);
        logService.operation(currentUser.userId(), "ENABLED".equals(status) ? "启用用户" : "禁用用户",
                "USER", id, "SUCCESS", null, request);
    }

    private void requireSuperAdmin(CurrentUser currentUser) {
        if (!currentUser.superAdmin()) {
            throw new cn.datong.standard.common.BusinessException(403, "只有超级管理员可以管理用户");
        }
    }

}
