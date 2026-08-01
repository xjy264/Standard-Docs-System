# Three-tier Permissions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付 Issue #5 的三类身份、资料单车间范围和历史提交业务下线，并保持历史数据及对象不变。

**Architecture:** 复用 `is_super_admin`、`sys_dept.dept_type` 和 `sys_doc_node.workshop_dept_id`，在现有认证、用户与资料 Service 中集中权限判断。前端只消费 `identityType` 和目录范围，不新增权限依赖或范围表。

**Tech Stack:** Java 21、Spring Boot 3、Spring Security、MyBatis-Plus、Flyway、Vue 3、TypeScript、Element Plus。

---

### Task 1: 身份、审批和用户管理

- [ ] 先在 `AuthServiceTest`、`ApprovalServiceTest`、`UserAdminServiceTest` 和 Controller 测试中加入三类身份、仅超管审批、有效组织、升降超管与最后一名超管保护用例，并确认失败原因来自旧行为。
- [ ] 增加 `identityType`，将兼容 `admin/permissions` 收敛为超管或空权限；普通用户不再读取历史授权。
- [ ] 将审批和用户管理接口统一限制为超管，新增 `promote-super-admin`、`demote-super-admin` 并移除旧普通管理员接口。
- [ ] 运行 `mvn -s /tmp/standard-docs-maven-central-settings.xml -Dtest=AuthServiceTest,ApprovalServiceTest,UserAdminServiceTest,UserControllerTest test`，预期全部通过。

### Task 2: 数据迁移和后台接口

- [ ] 添加新的 Flyway 迁移测试或静态断言，确认旧管理员角色停用、异常账号处理且不存在历史提交或附件删除语句。
- [ ] 追加迁移脚本，保留历史角色与关联，收紧有效组织和账号启用规则。
- [ ] 将组织写接口、角色、权限矩阵、日志、存储和配置管理接口改为超管专用；保留资料导航必需的组织只读接口。
- [ ] 运行相关 Controller 和迁移测试。

### Task 3: 资料权限与目录绑定

- [ ] 在 `DocWorkspaceServiceTest` 先加入科室跨科室、车间必要祖先、不同车间隐藏、文件共享写权限、文件夹拒绝、规章制度只读和回收站拒绝用例并确认失败。
- [ ] 在资料 Service 中集中身份和目录权限判断，树查询排除 `UPLOAD`，车间树只保留有效授权路径。
- [ ] 将 `DocNodeRequest` 的公开范围改为单值 `workshopDeptId`，实现继承、递归首次绑定、冲突拒绝和非空改绑限制。
- [ ] 运行 `mvn -s /tmp/standard-docs-maven-central-settings.xml -Dtest=DocWorkspaceServiceTest test`，预期全部通过。

### Task 4: 历史提交接口下线和附件拆分

- [ ] 先添加 MVC 测试，断言提交相关 URL 为 404，普通附件 URL 仍可用且保持资料权限校验。
- [ ] 从资料项和提交 Controller 移除提交路由，将普通附件预览、下载、删除、内联和票据下载移动到独立 Controller。
- [ ] 删除文件详情中的提交状态和记录调用，保留普通文件内容与附件功能。
- [ ] 运行提交与附件 Controller 测试。

### Task 5: 前端身份与资料交互

- [ ] 扩展前端认证类型为 `identityType`，普通用户控制台路由跳转资料页；控制台菜单和路由仅保留用户管理、注册审批。
- [ ] 用户页改为超管升降级；审批入口仅超管显示。
- [ ] 资料页按身份显示操作，文件夹使用单车间选择，车间隐藏文件夹与回收站操作，文件详情不展示提交业务。
- [ ] 运行 `npm run build`，修正所有 TypeScript 和模板错误。

### Task 6: 全量验证和本地集成

- [ ] 运行 Java 21 全量后端测试、前端 `npm ci && npm run build`、`git diff --check` 和敏感信息扫描。
- [ ] 在可用本地服务上执行 Flyway 迁移与三账号浏览器验证，记录截图和接口结果；环境不具备依赖时保留可复现命令和实际阻塞证据。
- [ ] 提交任务分支，合并回本地 `main`，在合并结果上重新运行后端测试和前端构建；不推送远程 `main`。
