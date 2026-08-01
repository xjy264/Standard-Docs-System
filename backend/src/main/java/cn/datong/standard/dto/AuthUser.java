package cn.datong.standard.dto;

import cn.datong.standard.entity.SysUser;

public record AuthUser(
        Long id,
        String username,
        String realName,
        String phone,
        Long deptId,
        Boolean isSuperAdmin,
        IdentityType identityType,
        boolean admin
) {
    public static AuthUser of(SysUser user, IdentityType identityType) {
        boolean superAdmin = Boolean.TRUE.equals(user.getIsSuperAdmin());
        return new AuthUser(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getPhone(),
                user.getDeptId(),
                user.getIsSuperAdmin(),
                identityType,
                superAdmin
        );
    }
}
