package cn.datong.standard.service;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.dto.UserView;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.mapper.SysDeptMapper;
import cn.datong.standard.mapper.SysRoleMapper;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserAdminServiceTest {

    @Test
    void superAdminCanPromoteValidUserToSuperAdmin() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        SysUser target = user(2L, 7L, false, "ENABLED");
        when(userMapper.selectById(2L)).thenReturn(target);
        UserAdminService service = service(userMapper, orgAssignmentService);

        service.promoteSuperAdmin(2L, new CurrentUser(1L, 25L, true));

        verify(orgAssignmentService).requireAssignableDept(7L);
        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getIsSuperAdmin()).isTrue();
    }

    @Test
    void ordinaryUserCannotPromoteSuperAdmin() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        UserAdminService service = service(userMapper, mock(OrgAssignmentService.class));

        assertThatThrownBy(() -> service.promoteSuperAdmin(2L, new CurrentUser(9L, 25L, false)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以设置超级管理员");
        verify(userMapper, never()).selectById(any());
    }

    @Test
    void superAdminCannotDemoteSelf() {
        UserAdminService service = service(mock(SysUserMapper.class), mock(OrgAssignmentService.class));

        assertThatThrownBy(() -> service.demoteSuperAdmin(1L, new CurrentUser(1L, 25L, true)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("不能取消自己的超级管理员身份");
    }

    @Test
    void cannotDemoteLastEnabledSuperAdmin() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(userMapper.selectById(2L)).thenReturn(user(2L, 25L, true, "ENABLED"));
        when(userMapper.selectCount(any())).thenReturn(1L);
        UserAdminService service = service(userMapper, mock(OrgAssignmentService.class));

        assertThatThrownBy(() -> service.demoteSuperAdmin(2L, new CurrentUser(1L, 25L, true)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("系统至少需要一名启用的超级管理员");
    }

    @Test
    void canDemoteAnotherSuperAdminWhenOneWillRemainEnabled() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(userMapper.selectById(2L)).thenReturn(user(2L, 25L, true, "ENABLED"));
        when(userMapper.selectCount(any())).thenReturn(2L);
        UserAdminService service = service(userMapper, mock(OrgAssignmentService.class));

        service.demoteSuperAdmin(2L, new CurrentUser(1L, 25L, true));

        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getIsSuperAdmin()).isFalse();
    }

    @Test
    void superAdminListCanFilterAcrossAllDepartments() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        SysUser target = user(2L, 25L, false, "ENABLED");
        target.setRealName("张三");
        target.setPhone("13900000001");
        SysUser otherDept = user(3L, 26L, false, "ENABLED");
        otherDept.setRealName("张四");
        otherDept.setPhone("13900000002");
        when(userMapper.selectList(any())).thenReturn(List.of(target, otherDept));
        when(orgAssignmentService.adminUserIds()).thenReturn(Set.of());
        when(orgAssignmentService.deptNames()).thenReturn(Map.of(25L, "计财科", 26L, "技术科"));
        when(orgAssignmentService.deptTypes()).thenReturn(Map.of(25L, "SECTION", 26L, "SECTION"));
        UserAdminService service = service(userMapper, orgAssignmentService);

        List<UserView> result = service.listUserViews(25L, null, "张", "139",
                new CurrentUser(1L, 25L, true));

        assertThat(result).extracting(UserView::id).containsExactly(2L);
        assertThat(result.getFirst().admin()).isFalse();
        assertThat(result.getFirst().identity()).isEqualTo("科室用户");
    }

    private UserAdminService service(SysUserMapper userMapper, OrgAssignmentService orgAssignmentService) {
        return new UserAdminService(userMapper, mock(SysUserRoleMapper.class), mock(SysRoleMapper.class),
                mock(SysDeptMapper.class), orgAssignmentService);
    }

    private SysUser user(Long id, Long deptId, boolean superAdmin, String status) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setDeptId(deptId);
        user.setIsSuperAdmin(superAdmin);
        user.setStatus(status);
        user.setRealName("用户" + id);
        user.setPhone("13900000000");
        user.setApprovalStatus("APPROVED");
        user.setDeleted(0);
        return user;
    }
}
