SET NAMES utf8mb4;

-- 旧角色与关联数据仅保留兼容，不再参与普通用户业务授权。
UPDATE sys_role
SET status = 'DISABLED',
    updated_at = CURRENT_TIMESTAMP
WHERE role_code IN ('SEGMENT_ADMIN', 'DEPT_ADMIN', 'DOC_MANAGER', 'STAFF', 'READONLY')
  AND status <> 'DISABLED';

SET @fallback_section_id := (
  SELECT id
  FROM sys_dept
  WHERE dept_type = 'SECTION'
    AND status = 'ENABLED'
    AND deleted = 0
  ORDER BY sort_order, id
  LIMIT 1
);

-- 历史超级管理员必须保留有效组织；优先迁入排序最前的有效科室。
UPDATE sys_user u
LEFT JOIN sys_dept d
  ON d.id = u.dept_id
 AND d.deleted = 0
 AND d.status = 'ENABLED'
 AND d.dept_type IN ('SECTION', 'WORKSHOP')
SET u.dept_id = @fallback_section_id,
    u.updated_at = CURRENT_TIMESTAMP
WHERE u.is_super_admin = 1
  AND u.deleted = 0
  AND d.id IS NULL
  AND @fallback_section_id IS NOT NULL;

-- 极端情况下没有有效科室时禁用异常超级管理员，避免继续以无效组织登录。
UPDATE sys_user u
LEFT JOIN sys_dept d
  ON d.id = u.dept_id
 AND d.deleted = 0
 AND d.status = 'ENABLED'
 AND d.dept_type IN ('SECTION', 'WORKSHOP')
SET u.status = 'DISABLED',
    u.updated_at = CURRENT_TIMESTAMP
WHERE u.is_super_admin = 1
  AND u.deleted = 0
  AND d.id IS NULL;

-- 其他异常账号保留原组织信息但先禁用，重新分配有效科室或车间后再启用。
UPDATE sys_user u
LEFT JOIN sys_dept d
  ON d.id = u.dept_id
 AND d.deleted = 0
 AND d.status = 'ENABLED'
 AND d.dept_type IN ('SECTION', 'WORKSHOP')
SET u.status = 'DISABLED',
    u.updated_at = CURRENT_TIMESTAMP
WHERE u.is_super_admin = 0
  AND u.deleted = 0
  AND d.id IS NULL
  AND u.status <> 'DISABLED';
