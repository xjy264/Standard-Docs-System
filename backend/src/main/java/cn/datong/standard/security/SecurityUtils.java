package cn.datong.standard.security;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {
    private SecurityUtils() {
    }

    public static CurrentUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CurrentUser currentUser)) {
            throw new BusinessException(401, "请先登录");
        }
        return currentUser;
    }

    public static CurrentUser requireSuperAdmin() {
        CurrentUser currentUser = currentUser();
        if (!currentUser.superAdmin()) {
            throw new BusinessException(403, "只有超级管理员可以访问后台管理");
        }
        return currentUser;
    }
}
