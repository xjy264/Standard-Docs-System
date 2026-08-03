package cn.datong.standard.service;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.AuthTokenResponse;
import cn.datong.standard.dto.IdentityType;
import cn.datong.standard.dto.LoginRequest;
import cn.datong.standard.dto.RegisterRequest;
import cn.datong.standard.entity.SysRegisterApproval;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.mapper.SysRegisterApprovalMapper;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    @Test
    void sectionUserLoginReturnsSectionIdentityAndEmptyCompatibilityPermissions() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        PermissionService permissionService = mock(PermissionService.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        SysUser user = approvedUser(10L, 25L, false);
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123!", "encoded-password")).thenReturn(true);
        when(orgAssignmentService.identityType(user)).thenReturn(IdentityType.SECTION_USER);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                permissionService,
                mock(OperationLogService.class),
                orgAssignmentService
        );

        AuthTokenResponse response = service.login(new LoginRequest(
                "13800000000", "Password123!", "captcha-id", CaptchaService.SLIDER_PASSED_CODE
        ), null);

        assertThat(response.user().identityType()).isEqualTo(IdentityType.SECTION_USER);
        assertThat(response.user().admin()).isFalse();
        assertThat(response.permissions()).isEmpty();
        verify(permissionService, never()).getEffectivePermissions(any(), any(Boolean.class));
    }

    @Test
    void approvedUserWithInvalidOrganizationCannotLogin() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        SysUser user = approvedUser(10L, 24L, false);
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123!", "encoded-password")).thenReturn(true);
        org.mockito.Mockito.doThrow(new BusinessException("该账号未分配有效科室或车间"))
                .when(orgAssignmentService).requireAssignableDept(24L);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                orgAssignmentService
        );

        assertThatThrownBy(() -> service.login(new LoginRequest(
                "13800000000", "Password123!", "captcha-id", CaptchaService.SLIDER_PASSED_CODE
        ), null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该账号未分配有效科室或车间");
    }

    @Test
    void registerRejectsUnassignableDept() {
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        org.mockito.Mockito.doThrow(new BusinessException("该组织不能直接配置用户，请选择具体科室或车间"))
                .when(orgAssignmentService).requireAssignableDeptForWrite(24L);
        AuthService service = new AuthService(
                mock(SysUserMapper.class),
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                orgAssignmentService
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "Password123!",
                "Password123!",
                "张三",
                "13800000000",
                24L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该组织不能直接配置用户，请选择具体科室或车间");
    }

    @Test
    void registerRejectsWeakPasswordBeforeCreatingUser() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "password",
                "password",
                "张三",
                "13800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("密码缺少大写字母、数字、特殊符号");

        verify(userMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void registerRejectsMismatchedConfirmPasswordBeforeCreatingUser() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "Password123!",
                "Password123@",
                "张三",
                "13800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("两次输入的密码不一致");

        verify(userMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void registerRejectsInvalidRealNameBeforeCreatingUser() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "Password123!",
                "Password123!",
                "ZhangSan",
                "13800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("真实姓名需为2-10位中文或中间点");

        verify(userMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void registerRejectsInvalidPhoneBeforeCreatingUser() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "Password123!",
                "Password123!",
                "张三",
                "12800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("请输入正确的手机号");

        verify(userMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void registerRejectsDuplicatedPhone() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        when(userMapper.selectCount(any())).thenReturn(1L);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.register(new RegisterRequest(
                "Password123!",
                "Password123!",
                "张三",
                "13800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessage("手机号已存在");

        verify(userMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void registerCreatesDisabledPendingUserAndPendingApproval() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysRegisterApprovalMapper approvalMapper = mock(SysRegisterApprovalMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        CaptchaService captchaService = mock(CaptchaService.class);
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(passwordEncoder.encode("Password123!")).thenReturn("encoded-password");
        doAnswer(invocation -> {
            SysUser user = invocation.getArgument(0);
            user.setId(100L);
            return 1;
        }).when(userMapper).insert(any(SysUser.class));
        AuthService service = new AuthService(
                userMapper,
                approvalMapper,
                passwordEncoder,
                captchaService,
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                orgAssignmentService
        );

        service.register(new RegisterRequest(
                "Password123!",
                "Password123!",
                "张三",
                "13800000000",
                25L,
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        ));

        ArgumentCaptor<SysUser> userCaptor = ArgumentCaptor.forClass(SysUser.class);
        ArgumentCaptor<SysRegisterApproval> approvalCaptor = ArgumentCaptor.forClass(SysRegisterApproval.class);
        verify(captchaService).verify("captcha-id", CaptchaService.SLIDER_PASSED_CODE);
        verify(orgAssignmentService).requireAssignableDeptForWrite(25L);
        verify(userMapper).insert(userCaptor.capture());
        verify(approvalMapper).insert(approvalCaptor.capture());
        SysUser user = userCaptor.getValue();
        assertThat(user.getUsername()).isEqualTo("13800000000");
        assertThat(user.getPhone()).isEqualTo("13800000000");
        assertThat(user.getPassword()).isEqualTo("encoded-password");
        assertThat(user.getDeptId()).isEqualTo(25L);
        assertThat(user.getStatus()).isEqualTo("DISABLED");
        assertThat(user.getApprovalStatus()).isEqualTo("PENDING");
        assertThat(user.getIsSuperAdmin()).isFalse();
        SysRegisterApproval approval = approvalCaptor.getValue();
        assertThat(approval.getUserId()).isEqualTo(100L);
        assertThat(approval.getApprovalStatus()).isEqualTo("PENDING");
        assertThat(approval.getCreatedAt()).isNotNull();
    }

    @Test
    void registerKeepsOrganizationLockUntilUserAndApprovalAreStored() throws Exception {
        assertThat(AuthService.class
                .getMethod("register", RegisterRequest.class)
                .getAnnotation(Transactional.class)).isNotNull();
    }

    @Test
    void pendingRegisteredUserCannotLoginBeforeApproval() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        SysUser user = new SysUser();
        user.setId(100L);
        user.setUsername("权限测试_注册用户");
        user.setPhone("13800000000");
        user.setPassword("encoded-password");
        user.setStatus("DISABLED");
        user.setApprovalStatus("PENDING");
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123", "encoded-password")).thenReturn(true);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(
                new LoginRequest(
                        "13800000000",
                        "Password123",
                        "captcha-id",
                        CaptchaService.SLIDER_PASSED_CODE
                ),
                null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessage("管理员审核中");
    }

    @Test
    void rejectedRegisteredUserSeesRejectedMessage() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        SysUser user = new SysUser();
        user.setId(100L);
        user.setPhone("13800000000");
        user.setPassword("encoded-password");
        user.setStatus("DISABLED");
        user.setApprovalStatus("REJECTED");
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123", "encoded-password")).thenReturn(true);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(
                new LoginRequest(
                        "13800000000",
                        "Password123",
                        "captcha-id",
                        CaptchaService.SLIDER_PASSED_CODE
                ),
                null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessage("注册申请已被拒绝，请联系管理员");
    }

    @Test
    void disabledApprovedUserSeesDisabledMessage() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        SysUser user = new SysUser();
        user.setId(100L);
        user.setPhone("13800000000");
        user.setPassword("encoded-password");
        user.setStatus("DISABLED");
        user.setApprovalStatus("APPROVED");
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123", "encoded-password")).thenReturn(true);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                mock(OperationLogService.class),
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(
                new LoginRequest(
                        "13800000000",
                        "Password123",
                        "captcha-id",
                        CaptchaService.SLIDER_PASSED_CODE
                ),
                null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessage("账号已禁用，请联系管理员");
    }

    @Test
    void deletedUserCannotLoginEvenWhenPasswordMatches() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
        OperationLogService logService = mock(OperationLogService.class);
        SysUser user = new SysUser();
        user.setId(100L);
        user.setPhone("13800000000");
        user.setPassword("encoded-password");
        user.setStatus("ENABLED");
        user.setApprovalStatus("APPROVED");
        user.setDeleted(1);
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Password123", "encoded-password")).thenReturn(true);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                jwtTokenProvider,
                mock(PermissionService.class),
                logService,
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(
                new LoginRequest(
                        "13800000000",
                        "Password123",
                        "captcha-id",
                        CaptchaService.SLIDER_PASSED_CODE
                ),
                null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessage("手机号或密码错误");
        verify(jwtTokenProvider, never()).createToken(any());
        verify(logService).login("13800000000", null, "FAIL", "手机号或密码错误", null);
    }

    @Test
    void loginWithPhoneSucceeds() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
        PermissionService permissionService = mock(PermissionService.class);
        OperationLogService logService = mock(OperationLogService.class);
        SysUser user = new SysUser();
        user.setId(1L);
        user.setDeptId(24L);
        user.setPhone("00000000000");
        user.setPassword("encoded-password");
        user.setStatus("ENABLED");
        user.setApprovalStatus("APPROVED");
        user.setIsSuperAdmin(true);
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Admin12345@@", "encoded-password")).thenReturn(true);
        when(jwtTokenProvider.createToken(1L)).thenReturn("token");
        when(permissionService.getEffectivePermissions(1L, true)).thenReturn(Set.of("*"));
        OrgAssignmentService orgAssignmentService = mock(OrgAssignmentService.class);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                jwtTokenProvider,
                permissionService,
                logService,
                orgAssignmentService
        );

        AuthTokenResponse response = service.login(new LoginRequest(
                "00000000000",
                "Admin12345@@",
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        ), null);

        assertThat(response.token()).isEqualTo("token");
        assertThat(response.user().id()).isEqualTo(1L);
        assertThat(response.user().admin()).isTrue();
        assertThat(response.permissions()).containsExactly("*");
        verify(logService).login("00000000000", 1L, "SUCCESS", null, null);
    }

    @Test
    void loginWithOldUsernameFails() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        OperationLogService logService = mock(OperationLogService.class);
        when(userMapper.selectOne(any())).thenReturn(null);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                mock(PasswordEncoder.class),
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                logService,
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(new LoginRequest(
                "admin",
                "Admin12345@@",
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        ), null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("手机号或密码错误");
        verify(logService).login("admin", null, "FAIL", "手机号或密码错误", null);
    }

    @Test
    void loginWithWrongPasswordFailsWithPhoneMessage() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        OperationLogService logService = mock(OperationLogService.class);
        SysUser user = new SysUser();
        user.setPhone("00000000000");
        user.setPassword("encoded-password");
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("wrong", "encoded-password")).thenReturn(false);
        AuthService service = new AuthService(
                userMapper,
                mock(SysRegisterApprovalMapper.class),
                passwordEncoder,
                mock(CaptchaService.class),
                mock(JwtTokenProvider.class),
                mock(PermissionService.class),
                logService,
                mock(OrgAssignmentService.class)
        );

        assertThatThrownBy(() -> service.login(new LoginRequest(
                "00000000000",
                "wrong",
                "captcha-id",
                CaptchaService.SLIDER_PASSED_CODE
        ), null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("手机号或密码错误");
        verify(logService).login("00000000000", null, "FAIL", "手机号或密码错误", null);
    }

    private SysUser approvedUser(Long id, Long deptId, boolean superAdmin) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setDeptId(deptId);
        user.setPhone("13800000000");
        user.setPassword("encoded-password");
        user.setStatus("ENABLED");
        user.setApprovalStatus("APPROVED");
        user.setIsSuperAdmin(superAdmin);
        user.setDeleted(0);
        return user;
    }
}
