# 接口说明

统一返回结构：

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {}
}
```

## 认证

- `GET /api/auth/captcha`：获取滑块验证码。
- `POST /api/auth/captcha/check`：校验滑块轨迹，返回登录和注册使用的一次性验证码凭证。
- `POST /api/auth/register`：注册，请求体包含 `phone`、`realName`、`deptId`、`password`、`confirmPassword`，不再填写用户名；前端使用单个树形级联控件，以“机关 / 车间”为一级分组，分别展示启用科室和启用车间，一级分组不可选，最终提交一个具体组织的 `deptId`；后端仍校验该组织为启用的可分配科室或车间；`realName` 仅允许 2-10 位中文和中间点，`phone` 必须为中国大陆 11 位手机号；密码需满足 8-20 位且包含大小写字母、数字、常见英文特殊符号。
- `POST /api/auth/login`：手机号登录，请求体包含 `phone`、`password`；登录成功后通过 `SDS_AUTH` HttpOnly Cookie 建立会话，并返回 `user` 和 `permissions`，不向前端返回 JWT。`user.identityType` 为 `SUPER_ADMIN`、`SECTION_USER` 或 `WORKSHOP_USER`；兼容字段 `admin` 仅超管为 `true`，普通用户 `permissions` 为空。
- `POST /api/auth/logout`：登出，清理登录 Cookie 和 CSRF Cookie。
- `GET /api/auth/me`：当前会话信息，身份和兼容字段规则与登录接口一致。
- 已登录的非 GET/HEAD/OPTIONS 请求必须携带 `X-XSRF-TOKEN` 请求头，值来自同名 CSRF Cookie。

## 注册审批

- `GET /api/approvals/pending`：超级管理员查询全部待审批申请。
- `GET /api/approvals/history`：超级管理员查询全部已同意和已拒绝记录。
- `POST /api/approvals/{id}/approve`：超级管理员审批通过。
- `POST /api/approvals/{id}/reject`：超级管理员审批拒绝。

## 组织与用户

- `GET /api/depts/tree`：组织树。
- `GET /api/depts/navigation`：旧组织导航接口，保留兼容控制台和历史页面。
- `GET /api/depts/overview`：超级管理员查询组织管理列表，仅返回 `deptType` 为 `SECTION` 或 `WORKSHOP` 的具体单位，并包含直属用户数、资料入口数和状态。
- `GET /api/sections/navigation?moduleType=INTERNAL|RULES`：返回固定资料侧边栏；不传 `moduleType` 默认为 `INTERNAL`。`INTERNAL` 按固定顺序返回九个科室，`RULES` 先返回技术规章、技术文件、管理办法，再返回同样的九个科室。
- `POST /api/depts`：超级管理员新建科室或车间，`deptType` 仅接受 `SECTION` 或 `WORKSHOP`。
- `PUT /api/depts/{id}`：修改非固定组织节点的名称、编码、排序和状态，已有 `deptType` 与 `parentId` 保持不变；固定资料侧边栏节点返回 `403 固定资料侧边栏不允许修改`。
- `DELETE /api/depts/{id}`：超级管理员软删除空科室或空车间，并记录操作日志；存在关联用户、待审批账号、资料、提交记录或车间范围引用时拒绝删除，固定资料侧边栏和其他非科室/车间节点继续返回 `403`。
- `GET /api/users`：用户列表，仅返回审核通过的用户。
- `POST /api/users`：创建用户。
- `PUT /api/users/{id}`：修改用户。
- `POST /api/users/{id}/reset-password`：超级管理员重置密码，请求体包含 `password` 和 `confirmPassword`，需满足强密码规则且两次一致。
- `POST /api/users/{id}/enable`：超级管理员启用用户；用户必须属于有效科室或车间，且不能使启用超管保护失效。
- `POST /api/users/{id}/disable`：超级管理员禁用用户；禁止禁用最后一名启用超级管理员。
- `POST /api/users/{id}/promote-super-admin`：超级管理员将用户设为超级管理员。
- `POST /api/users/{id}/demote-super-admin`：超级管理员取消其他用户的超级管理员身份；禁止自降级和移除最后一名启用超级管理员。

## 历史权限管理

- 角色、权限矩阵及用户单独权限接口仅保留后端兼容，并统一限制为超级管理员访问。
- 普通用户业务身份和资料能力不读取这些接口维护的历史授权。

## 首页

- `/dashboard`：前端首页不展示侧边栏，只提供“内业资料”和“规章制度”两个入口；点击后进入第一个可见科室。
- `GET /api/dashboard/stats`、`GET /api/dashboard/section-file-tree`：保留兼容历史统计接口，当前首页入口不依赖这两个接口。

## 内业资料与规章制度

- `GET /api/doc-tree?sectionDeptId=1&moduleType=INTERNAL`：查询多级资料目录树。超管和科室用户查看全部非 `UPLOAD` 节点；车间用户可查看未指定车间的共享只读目录，以及指定本人车间的独占目录，其他车间目录和历史冲突路径不返回；规章制度树只读。
- `POST /api/doc-nodes/folders`：超管或科室用户新增文件夹。请求体包含 `sectionDeptId`、`parentId`、`nodeName`、`docYear`、`sortOrder`、`moduleType`、`workshopDeptId`；内业资料中空值表示全部车间只读，单个车间 ID 表示仅该车间可见并可维护文件，规章制度忽略该值。
- `POST /api/doc-nodes/files`：新增普通文件，请求体或表单包含 `sectionDeptId`、`parentId`、`nodeName`、`moduleType`、`fileType`、`docYear`、`sortOrder`。超管和科室用户可跨科室新增；车间用户仅可在绑定本人车间的内业文件夹新增，文件范围由后端从父目录继承。
- `PUT /api/doc-nodes/{id}`：超管和科室用户可编辑全部目录与文件；车间用户只能编辑本人车间授权目录中的文件。文件夹首次绑定递归绑定无冲突后代；已绑定且非空时禁止改绑或取消绑定。
- `DELETE /api/doc-nodes/{id}`：超管和科室用户可删除目录或文件；车间用户仅可普通删除本人车间授权目录中的文件。文件夹存在子节点时禁止删除。
- `GET /api/doc-nodes/recycle-bin?sectionDeptId=1&moduleType=INTERNAL`：超管和科室用户查看所属科室共享回收站；车间用户访问返回 403。
- `POST /api/doc-nodes/{id}/restore`：超管和科室用户恢复文件到同科室、同模块目录，目标目录已有同名文件时拒绝。
- `GET /api/doc-categories?sectionDeptId=1`：查询科室下旧二级侧边栏，保留兼容历史页面和旧数据。
- `POST /api/doc-categories`：本科室用户或超级管理员新增二级侧边栏。
- `PUT /api/doc-categories/{id}`：本科室用户或超级管理员修改二级侧边栏名称和排序。
- `DELETE /api/doc-categories/{id}`：本科室用户或超级管理员删除二级侧边栏。
- `GET /api/doc-items?categoryId=1`：查询二级侧边栏下资料入口表格。
- `GET /api/doc-items/{id}`：按所在目录权限查询普通文件详情和正文附件；未指定车间的目录允许全部车间读取，指定目录仅目标车间读取，详情访问与资料树范围保持一致。
- `POST /api/doc-items/{id}/issued-attachments`、`POST /api/doc-items/{id}/body-attachments`：按文件编辑权限上传普通文件附件，同一文件同一时间只允许一个当前有效正文附件。
- `GET /api/doc-item-attachments/{id}/download`：下载下达文件附件。
- `GET /api/doc-item-attachments/{id}/preview`：查询下达文件附件预览信息；PDF 和图片返回 `inline` 预览地址并依赖登录 Cookie 访问，Word、Excel、PPT 返回 OnlyOffice 预览配置和短时附件访问票据 URL，不返回登录 JWT；未配置 OnlyOffice 时返回普通用户可读提示。前端本地开发时默认将 Office 文件下载地址指向 `http://host.docker.internal:8010`，OnlyOffice 容器需配置 `ONLYOFFICE_ALLOW_PRIVATE_IP_ADDRESS=true` 才能拉取本机后端文件；特殊部署可通过 `VITE_ONLYOFFICE_FILE_BASE` 覆盖。
- `GET /api/doc-item-attachments/{id}/inline`：下达文件附件内联预览文件流，支持 PDF 和图片直接在浏览器中预览。
- `GET /api/doc-item-attachments/{id}/ticket-download?ticket=...`：OnlyOffice 使用的短时附件访问地址，票据只绑定当前附件并默认 5 分钟有效。
- `DELETE /api/doc-item-attachments/{id}`：按文件编辑权限软删除普通文件正文附件，真实文件暂不删除。
- 历史提交创建、查询、删除和提交附件下载路由已下线；历史数据库记录及 MinIO 对象保持不变。

## 通知

- `GET /api/notifications`：通知列表。
- `GET /api/notifications/unread-count`：未读通知数量。
- `POST /api/notifications/{id}/read`：标记通知已读。

## 系统错误与 Bug 统计

错误统计入口位于通知台的“系统错误”页签，仅超级管理员可见。普通用户仍只看到自己的提醒。

- `GET /api/error-events`：超级管理员分页查询系统错误，支持 `source`、`severity`、`resolved`、`keyword`、`startTime`、`endTime`、`page`、`size`。
- `GET /api/error-events/{id}`：超级管理员查看错误详情，包含后端堆栈、前端堆栈、接口、用户、组织、浏览器和版本信息。
- `POST /api/error-events/frontend`：登录用户前端错误上报接口，读取和导出仍仅限超级管理员。
- `POST /api/error-events/{id}/resolve`：超级管理员标记错误已处理，请求体包含 `remark`。
- `GET /api/error-events/export`：超级管理员导出 ZIP 故障包。
- 后端响应头包含 `X-Trace-Id`；500 类错误返回“错误编号”，普通页面不展示程序堆栈。
