package cn.datong.standard.controller;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.mapper.*;
import cn.datong.standard.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AdminControllerAccessTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ordinaryUsersCannotAccessHistoricalPermissionMatrix() {
        authenticateOrdinary();
        PermissionMatrixController controller = new PermissionMatrixController(
                mock(SysUserMapper.class), mock(SysPermissionMapper.class),
                mock(SysUserPermissionMapper.class), mock(PermissionService.class));

        assertForbidden(() -> controller.matrix(25L));
    }

    @Test
    void ordinaryUsersCannotAccessLogsStorageOrSystemConfig() {
        authenticateOrdinary();
        assertForbidden(() -> new LogController(mock(SysOperationLogMapper.class), mock(SysLoginLogMapper.class),
                mock(PermissionService.class)).operations());
        assertForbidden(() -> new StorageController(mock(SysDocAttachmentMapper.class),
                mock(PermissionService.class)).stats());
        assertForbidden(() -> new SystemConfigController(mock(SysSystemConfigMapper.class),
                mock(PermissionService.class)).list());
    }

    @Test
    void ordinaryUsersCannotAccessLegacyDashboardStatistics() {
        authenticateOrdinary();
        DashboardController controller = new DashboardController(
                mock(SysUserMapper.class), mock(SysDocItemMapper.class), mock(SysNotificationMapper.class),
                mock(SysDocSubmissionMapper.class), mock(SysDocAttachmentMapper.class),
                mock(SysRegisterApprovalMapper.class), mock(SysDeptMapper.class), mock(SysDocCategoryMapper.class));

        assertForbidden(controller::stats);
        assertForbidden(controller::sectionFileTree);
    }

    @Test
    void ordinaryUsersCannotAccessOrganizationManagementViews() {
        authenticateOrdinary();
        DeptController controller = new DeptController(
                mock(SysDeptMapper.class), mock(SysUserMapper.class), mock(PermissionService.class),
                mock(UserAdminService.class), mock(OrgAssignmentService.class),
                mock(DeptOverviewService.class), mock(DeptNavigationService.class),
                mock(OperationLogService.class));

        assertForbidden(controller::overview);
        assertForbidden(() -> controller.detail(25L));
        assertForbidden(() -> controller.users(25L));
    }

    private void authenticateOrdinary() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(9L, 25L, false), null, List.of()));
    }

    private void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
        assertThatThrownBy(callable)
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以访问后台管理");
    }
}
