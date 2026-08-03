package cn.datong.standard.service;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.entity.SysDept;
import cn.datong.standard.entity.SysRole;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.entity.SysUserRole;
import cn.datong.standard.mapper.SysDeptMapper;
import cn.datong.standard.mapper.SysRoleMapper;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrgAssignmentServiceTest {

    @Test
    void agencyWithChildDepartmentsCannotAssignUsers() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        when(deptMapper.selectList(any())).thenReturn(List.of(
                dept(24L, 0L, "机关"),
                dept(25L, 24L, "计财科")
        ));
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                mock(SysUserMapper.class),
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        assertThat(service.canAssignUsers(24L)).isFalse();
        assertThatThrownBy(() -> service.requireAssignableDept(24L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该组织不能直接配置用户，请选择具体科室或车间");
    }

    @Test
    void sectionAndWorkshopCanAssignUsers() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        when(deptMapper.selectList(any())).thenReturn(List.of(
                dept(24L, 0L, "机关"),
                dept(25L, 24L, "计财科"),
                dept(7L, 0L, "秦皇岛房建车间")
        ));
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                mock(SysUserMapper.class),
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        assertThat(service.canAssignUsers(25L)).isTrue();
        assertThat(service.canAssignUsers(7L)).isTrue();
    }

    @Test
    void detailDoesNotTreatHistoricalRoleAsAdministrator() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        SysUser admin = user(19L, 25L, "何悦");
        SysUser normal = user(20L, 25L, "张明");
        when(deptMapper.selectList(any())).thenReturn(List.of(
                dept(24L, 0L, "机关"),
                dept(25L, 24L, "计财科")
        ));
        when(deptMapper.selectById(25L)).thenReturn(dept(25L, 24L, "计财科"));
        when(userMapper.selectList(any())).thenReturn(List.of(admin, normal));
        when(roleMapper.selectOne(any())).thenReturn(role(2L, "SEGMENT_ADMIN"));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(userRole(19L, 2L)));
        OrgAssignmentService service = new OrgAssignmentService(deptMapper, userMapper, userRoleMapper, roleMapper);

        DeptDetail detail = service.detail(25L);

        assertThat(detail.assignable()).isTrue();
        assertThat(detail.users()).extracting("realName").containsExactly("何悦", "张明");
        assertThat(detail.admins()).isEmpty();
    }

    @Test
    void agencyDetailIsNotViewable() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        when(deptMapper.selectById(24L)).thenReturn(dept(24L, 0L, "机关"));
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                mock(SysUserMapper.class),
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        assertThatThrownBy(() -> service.detail(24L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("机关不直接查看详情");
    }

    @Test
    void deleteRejectsOrganizationWithUsersIncludingPendingRegistrations() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(deptMapper.selectActiveByIdForUpdate(25L)).thenReturn(dept(25L, 24L, "计财科"));
        when(userMapper.selectCount(any())).thenReturn(1L);
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                userMapper,
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        assertThatThrownBy(() -> service.deleteDept(25L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该科室仍有关联用户或待审批账号，请先迁移后再删除");

        verify(deptMapper, never()).deleteById(25L);
    }

    @Test
    void deleteRejectsOrganizationReferencedByDocuments() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(deptMapper.selectActiveByIdForUpdate(7L)).thenReturn(dept(7L, 0L, "秦皇岛房建车间"));
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(deptMapper.countBusinessReferences(7L)).thenReturn(2L);
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                userMapper,
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        assertThatThrownBy(() -> service.deleteDept(7L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该车间仍被资料或权限范围使用，请先清理后再删除");

        verify(deptMapper, never()).deleteById(7L);
    }

    @Test
    void deleteSoftDeletesEmptyOrganization() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(deptMapper.selectActiveByIdForUpdate(7L)).thenReturn(dept(7L, 0L, "秦皇岛房建车间"));
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(deptMapper.countBusinessReferences(7L)).thenReturn(0L);
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                userMapper,
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        service.deleteDept(7L);

        verify(deptMapper).deleteById(7L);
    }

    @Test
    void registrationValidationUsesSharedOrganizationLock() {
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        when(deptMapper.selectActiveByIdForShare(25L)).thenReturn(dept(25L, 24L, "计财科"));
        OrgAssignmentService service = new OrgAssignmentService(
                deptMapper,
                mock(SysUserMapper.class),
                mock(SysUserRoleMapper.class),
                mock(SysRoleMapper.class)
        );

        service.requireAssignableDeptForWrite(25L);

        verify(deptMapper).selectActiveByIdForShare(25L);
    }

    private SysDept dept(Long id, Long parentId, String name) {
        SysDept dept = new SysDept();
        dept.setId(id);
        dept.setParentId(parentId);
        dept.setDeptName(name);
        dept.setStatus("ENABLED");
        dept.setDeptType(name.contains("车间") ? "WORKSHOP" : name.equals("机关") ? "AGENCY" : "SECTION");
        return dept;
    }

    private SysUser user(Long id, Long deptId, String realName) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setDeptId(deptId);
        user.setRealName(realName);
        user.setUsername("u" + id);
        user.setIsSuperAdmin(false);
        return user;
    }

    private SysRole role(Long id, String roleCode) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleCode(roleCode);
        return role;
    }

    private SysUserRole userRole(Long userId, Long roleId) {
        SysUserRole row = new SysUserRole();
        row.setUserId(userId);
        row.setRoleId(roleId);
        return row;
    }
}
