package cn.datong.standard.service;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.ApprovalView;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.entity.SysDept;
import cn.datong.standard.entity.SysRegisterApproval;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.entity.SysUserRole;
import cn.datong.standard.mapper.SysDeptMapper;
import cn.datong.standard.mapper.SysRegisterApprovalMapper;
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

class ApprovalServiceTest {

    @Test
    void superAdminCanSeeAllPendingApprovals() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        when(approvalMapper.selectList(any())).thenReturn(List.of(approval(1L, 10L), approval(2L, 20L)));
        ApprovalService service = service(approvalMapper, mock(SysUserMapper.class), mock(SysDeptMapper.class));

        List<ApprovalView> result = service.pending(new CurrentUser(1L, 25L, true));

        assertThat(result).extracting(ApprovalView::id).containsExactly(1L, 2L);
    }

    @Test
    void anyOrdinaryUserCannotAccessPendingOrHistory() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        ApprovalService service = service(approvalMapper, mock(SysUserMapper.class), mock(SysDeptMapper.class));
        CurrentUser ordinary = new CurrentUser(19L, 25L, false);

        assertThatThrownBy(() -> service.pending(ordinary))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以审核注册申请");
        assertThatThrownBy(() -> service.history(ordinary))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以审核注册申请");
        verify(approvalMapper, never()).selectList(any());
    }

    @Test
    void ordinaryUserCannotApproveOrReject() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        ApprovalService service = service(approvalMapper, mock(SysUserMapper.class), mock(SysDeptMapper.class));
        CurrentUser ordinary = new CurrentUser(19L, 25L, false);

        assertThatThrownBy(() -> service.approve(2L, ordinary))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以审核注册申请");
        assertThatThrownBy(() -> service.reject(2L, "不通过", ordinary))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有超级管理员可以审核注册申请");
        verify(approvalMapper, never()).selectById(any());
    }

    @Test
    void pendingViewContainsUserPhoneAndDeptName() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysDeptMapper deptMapper = mock(SysDeptMapper.class);
        when(approvalMapper.selectList(any())).thenReturn(List.of(approval(1L, 10L)));
        SysUser user = user(10L, 25L);
        user.setPhone("13800000000");
        when(userMapper.selectById(10L)).thenReturn(user);
        when(deptMapper.selectById(25L)).thenReturn(dept(25L, "技术科"));
        ApprovalService service = service(approvalMapper, userMapper, deptMapper);

        List<ApprovalView> result = service.pending(new CurrentUser(1L, 25L, true));

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.userRealName()).isEqualTo("用户10");
            assertThat(item.phone()).isEqualTo("13800000000");
            assertThat(item.deptName()).isEqualTo("技术科");
        });
    }

    @Test
    void approveEnablesUserWithoutAssigningHistoricalRole() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
        SysRegisterApproval approval = approval(1L, 10L);
        SysUser target = user(10L, 25L);
        target.setStatus("DISABLED");
        target.setApprovalStatus("PENDING");
        when(approvalMapper.selectById(1L)).thenReturn(approval);
        when(userMapper.selectById(10L)).thenReturn(target);
        ApprovalService service = new ApprovalService(
                approvalMapper, userMapper, mock(SysDeptMapper.class), userRoleMapper, mock(SysRoleMapper.class));

        SysUser result = service.approve(1L, new CurrentUser(1L, 25L, true));

        assertThat(result.getStatus()).isEqualTo("ENABLED");
        assertThat(result.getApprovalStatus()).isEqualTo("APPROVED");
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void rejectDisablesUser() {
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysRegisterApproval approval = approval(1L, 10L);
        SysUser target = user(10L, 25L);
        when(approvalMapper.selectById(1L)).thenReturn(approval);
        when(userMapper.selectById(10L)).thenReturn(target);
        ApprovalService service = service(approvalMapper, userMapper, mock(SysDeptMapper.class));

        SysUser result = service.reject(1L, "资料不完整", new CurrentUser(1L, 25L, true));

        assertThat(result.getStatus()).isEqualTo("DISABLED");
        assertThat(result.getApprovalStatus()).isEqualTo("REJECTED");
        assertThat(approval.getRejectReason()).isEqualTo("资料不完整");
    }

    private ApprovalService service(SysRegisterApprovalMapper approvalMapper,
                                    SysUserMapper userMapper,
                                    SysDeptMapper deptMapper) {
        return new ApprovalService(approvalMapper, userMapper, deptMapper,
                mock(SysUserRoleMapper.class), mock(SysRoleMapper.class));
    }

    private SysRegisterApproval approval(Long id, Long userId) {
        SysRegisterApproval approval = new SysRegisterApproval();
        approval.setId(id);
        approval.setUserId(userId);
        approval.setApprovalStatus("PENDING");
        return approval;
    }

    private SysUser user(Long id, Long deptId) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setDeptId(deptId);
        user.setRealName("用户" + id);
        user.setIsSuperAdmin(false);
        return user;
    }

    private SysDept dept(Long id, String name) {
        SysDept dept = new SysDept();
        dept.setId(id);
        dept.setDeptName(name);
        return dept;
    }
}
