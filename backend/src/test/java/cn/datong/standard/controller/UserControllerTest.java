package cn.datong.standard.controller;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.dto.ResetPasswordRequest;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.mapper.SysUserPermissionMapper;
import cn.datong.standard.mapper.SysUserRoleMapper;
import cn.datong.standard.service.OperationLogService;
import cn.datong.standard.service.OrgAssignmentService;
import cn.datong.standard.service.PermissionService;
import cn.datong.standard.service.UserAdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserControllerTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ordinaryUserCannotListUsers() {
        authenticate(new CurrentUser(9L, 25L, false));
        UserAdminService userAdminService = mock(UserAdminService.class);
        UserController controller = controller(mock(SysUserMapper.class), userAdminService,
                mock(OrgAssignmentService.class), mock(PasswordEncoder.class), mock(OperationLogService.class));

        assertThatThrownBy(() -> controller.list(null, null, null, null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以管理用户");
        verify(userAdminService, never()).listUserViews(any(), any(), any(), any(), any());
    }

    @Test
    void createAlwaysCreatesOrdinaryUserInValidOrganization() {
        authenticate(new CurrentUser(1L, 25L, true));
        SysUserMapper userMapper = mock(SysUserMapper.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode("Password123!")).thenReturn("encoded");
        UserController controller = controller(userMapper, mock(UserAdminService.class),
                orgAssignmentService, encoder, mock(OperationLogService.class));
        SysUser request = new SysUser();
        request.setPhone("13800000000");
        request.setPassword("Password123!");
        request.setDeptId(7L);
        request.setIsSuperAdmin(true);

        controller.create(request);

        verify(orgAssignmentService).requireAssignableDeptForWrite(7L);
        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getIsSuperAdmin()).isFalse();
        assertThat(captor.getValue().getPassword()).isEqualTo("encoded");
    }

    @Test
    void createAndUpdateKeepOrganizationLockUntilUserWriteCompletes() throws Exception {
        assertThat(UserController.class.getMethod("create", SysUser.class)
                .getAnnotation(Transactional.class)).isNotNull();
        assertThat(UserController.class.getMethod("update", Long.class, SysUser.class)
                .getAnnotation(Transactional.class)).isNotNull();
    }

    @Test
    void promoteAndDemoteSuperAdminUseDedicatedServiceAndWriteLogs() {
        authenticate(new CurrentUser(1L, 25L, true));
        UserAdminService userAdminService = mock(UserAdminService.class);
        OperationLogService logService = mock(OperationLogService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        UserController controller = controller(mock(SysUserMapper.class), userAdminService,
                mock(OrgAssignmentService.class), mock(PasswordEncoder.class), logService);

        controller.promoteSuperAdmin(2L, request);
        controller.demoteSuperAdmin(2L, request);

        verify(userAdminService).promoteSuperAdmin(2L, new CurrentUser(1L, 25L, true));
        verify(userAdminService).demoteSuperAdmin(2L, new CurrentUser(1L, 25L, true));
        verify(logService).operation(1L, "设置超级管理员", "USER", 2L, "SUCCESS", null, request);
        verify(logService).operation(1L, "取消超级管理员", "USER", 2L, "SUCCESS", null, request);
    }

    @Test
    void resetPasswordWritesEncodedPasswordAndLog() {
        authenticate(new CurrentUser(1L, 25L, true));
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        OperationLogService logService = mock(OperationLogService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        SysUser user = user(50L);
        when(userMapper.selectById(50L)).thenReturn(user);
        when(passwordEncoder.encode("Password123!")).thenReturn("encoded-password");
        UserController controller = controller(userMapper, mock(UserAdminService.class),
                mock(OrgAssignmentService.class), passwordEncoder, logService);

        controller.resetPassword(50L, new ResetPasswordRequest("Password123!", "Password123!"), null, request);

        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getPassword()).isEqualTo("encoded-password");
        verify(logService).operation(1L, "重置密码", "USER", 50L, "SUCCESS", null, request);
    }

    @Test
    void ordinaryUserCannotResetPasswordOrReadHistoricalPermissions() {
        authenticate(new CurrentUser(9L, 25L, false));
        SysUserMapper userMapper = mock(SysUserMapper.class);
        UserController controller = controller(userMapper, mock(UserAdminService.class),
                mock(OrgAssignmentService.class), mock(PasswordEncoder.class), mock(OperationLogService.class));

        assertThatThrownBy(() -> controller.resetPassword(9L,
                new ResetPasswordRequest("Password123!", "Password123!"), null, null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以管理用户");
        assertThatThrownBy(() -> controller.effectivePermissions(9L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以管理用户");
        verify(userMapper, never()).selectById(any());
    }

    private UserController controller(SysUserMapper userMapper,
                                      UserAdminService userAdminService,
                                      OrgAssignmentService orgAssignmentService,
                                      PasswordEncoder passwordEncoder,
                                      OperationLogService logService) {
        return new UserController(
                userMapper,
                mock(SysUserRoleMapper.class),
                mock(SysUserPermissionMapper.class),
                mock(PermissionService.class),
                userAdminService,
                orgAssignmentService,
                passwordEncoder,
                logService
        );
    }

    private void authenticate(CurrentUser currentUser) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
    }

    private SysUser user(Long id) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername("q1");
        return user;
    }
}
