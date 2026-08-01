package cn.datong.standard.controller;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.mapper.SysPermissionMapper;
import cn.datong.standard.mapper.SysRoleMapper;
import cn.datong.standard.mapper.SysRolePermissionMapper;
import cn.datong.standard.service.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class RoleControllerTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ordinaryUserCannotReadHistoricalRoles() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(3L, 2L, false), null, List.of())
        );
        SysPermissionMapper permissionMapper = mock(SysPermissionMapper.class);
        RoleController controller = new RoleController(
                mock(SysRoleMapper.class), permissionMapper, mock(SysRolePermissionMapper.class), mock(PermissionService.class));

        assertThatThrownBy(controller::permissions)
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以访问后台管理");
        verify(permissionMapper, never()).selectList(org.mockito.ArgumentMatchers.any());
    }
}
