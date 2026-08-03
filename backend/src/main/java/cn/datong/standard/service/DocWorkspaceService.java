package cn.datong.standard.service;

import cn.datong.standard.common.BusinessException;
import cn.datong.standard.dto.DeptNavigationItem;
import cn.datong.standard.dto.DocNodeRequest;
import cn.datong.standard.dto.DocRecycleBinItem;
import cn.datong.standard.dto.DocUploadRequirementRequest;
import cn.datong.standard.entity.SysDept;
import cn.datong.standard.entity.SysDocAttachment;
import cn.datong.standard.entity.SysDocCategory;
import cn.datong.standard.entity.SysDocItem;
import cn.datong.standard.entity.SysDocItemAttachment;
import cn.datong.standard.entity.SysDocItemWorkshopScope;
import cn.datong.standard.entity.SysDocNode;
import cn.datong.standard.entity.SysDocNodeWorkshopScope;
import cn.datong.standard.entity.SysRepairProjectTemplate;
import cn.datong.standard.entity.SysRepairProjectTemplateItem;
import cn.datong.standard.entity.SysDocSubmission;
import cn.datong.standard.entity.SysDocUploadRequirement;
import cn.datong.standard.entity.SysUser;
import cn.datong.standard.mapper.SysDeptMapper;
import cn.datong.standard.mapper.SysDocAttachmentMapper;
import cn.datong.standard.mapper.SysDocCategoryMapper;
import cn.datong.standard.mapper.SysDocItemMapper;
import cn.datong.standard.mapper.SysDocItemAttachmentMapper;
import cn.datong.standard.mapper.SysDocItemWorkshopScopeMapper;
import cn.datong.standard.mapper.SysDocNodeMapper;
import cn.datong.standard.mapper.SysDocNodeWorkshopScopeMapper;
import cn.datong.standard.mapper.SysDocSubmissionMapper;
import cn.datong.standard.mapper.SysDocUploadRequirementMapper;
import cn.datong.standard.mapper.SysRepairProjectTemplateItemMapper;
import cn.datong.standard.mapper.SysRepairProjectTemplateMapper;
import cn.datong.standard.mapper.SysUserMapper;
import cn.datong.standard.storage.FileStorageService;
import cn.datong.standard.storage.StoredObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DocWorkspaceService {
    private static final String MODULE_INTERNAL = "INTERNAL";
    private static final String MODULE_RULES = "RULES";
    private static final String DEFAULT_REPAIR_TEMPLATE_LIBRARY_NAME = "房建大修模板库";
    private static final String BODY_ATTACHMENT_EXISTS_MESSAGE = "请先删除原有文件后再上传";
    private static final Set<String> ALLOWED_UPLOAD_EXTENSIONS = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "png", "jpg", "jpeg", "gif", "bmp", "webp",
            "zip", "rar", "7z", "dwg", "dxf", "txt"
    );

    private final SysDeptMapper deptMapper;
    private final SysUserMapper userMapper;
    private final SysDocCategoryMapper categoryMapper;
    private final SysDocItemMapper itemMapper;
    private final SysDocNodeMapper nodeMapper;
    private final SysDocSubmissionMapper submissionMapper;
    private final SysDocAttachmentMapper attachmentMapper;
    private final SysDocUploadRequirementMapper requirementMapper;
    private final SysDocItemAttachmentMapper itemAttachmentMapper;
    private final SysDocItemWorkshopScopeMapper itemWorkshopScopeMapper;
    private final SysDocNodeWorkshopScopeMapper nodeWorkshopScopeMapper;
    private final SysRepairProjectTemplateMapper repairTemplateMapper;
    private final SysRepairProjectTemplateItemMapper repairTemplateItemMapper;
    private final FileStorageService storageService;
    private final OrgAssignmentService orgAssignmentService;
    @Value("${app.recycle-bin.retention-days:30}")
    private int recycleBinRetentionDays;

    public List<DeptNavigationItem> sections() {
        return sections(MODULE_INTERNAL);
    }

    public List<DeptNavigationItem> sections(String moduleType) {
        return sectionDepts(moduleType).stream()
                .map(dept -> new DeptNavigationItem(
                        dept.getId(),
                        dept.getParentId(),
                        dept.getDeptName(),
                        dept.getDeptCode(),
                        dept.getSortOrder(),
                        dept.getStatus(),
                        List.of()))
                .toList();
    }

    public List<SysDocCategory> categories(Long sectionDeptId) {
        requireSection(sectionDeptId);
        return categoryMapper.selectList(new LambdaQueryWrapper<SysDocCategory>()
                .eq(SysDocCategory::getSectionDeptId, sectionDeptId)
                .eq(SysDocCategory::getDeleted, 0)
                .orderByAsc(SysDocCategory::getSortOrder)
                .orderByAsc(SysDocCategory::getId));
    }

    public List<SysDocNode> documentTree(Long sectionDeptId) {
        return documentTree(null, null, false, sectionDeptId, null, MODULE_INTERNAL);
    }

    public List<SysDocNode> documentTree(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId, String businessType) {
        return documentTree(userId, userDeptId, superAdmin, sectionDeptId, businessType, MODULE_INTERNAL);
    }

    public List<SysDocNode> documentTree(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId, String businessType, String moduleType) {
        String normalizedBusinessType = normalizeBusinessTypeOrNull(businessType);
        String normalizedModuleType = normalizeModuleType(moduleType);
        requireSectionModule(sectionDeptId, normalizedModuleType);
        boolean restrictWorkshopNodes = MODULE_INTERNAL.equals(normalizedModuleType)
                && !superAdmin
                && isWorkshop(userDeptId);
        List<SysDocNode> nodes = Objects.requireNonNullElse(nodeMapper.selectList(new LambdaQueryWrapper<SysDocNode>()
                .eq(SysDocNode::getSectionDeptId, sectionDeptId)
                .eq(SysDocNode::getModuleType, normalizedModuleType)
                .eq(SysDocNode::getDeleted, 0)
                .orderByAsc(SysDocNode::getSortOrder)
                .orderByAsc(SysDocNode::getId)), List.of());
        fillNodeItemInfo(nodes);
        fillNodeWorkshopScopes(nodes);
        nodes = nodes.stream()
                .filter(node -> normalizedModuleType.equals(normalizeModuleType(node.getModuleType())))
                .filter(node -> !"FILE".equalsIgnoreCase(node.getNodeType())
                        || normalizedBusinessType == null
                        || normalizedBusinessType.equalsIgnoreCase(node.getBusinessType()))
                .filter(node -> !"FILE".equalsIgnoreCase(node.getNodeType())
                        || !"UPLOAD".equalsIgnoreCase(node.getBusinessType()))
                .toList();
        Map<Long, SysDocNode> nodeMap = nodes.stream()
                .peek(node -> node.setChildren(new ArrayList<>()))
                .collect(Collectors.toMap(SysDocNode::getId, Function.identity(), (a, b) -> a));
        List<SysDocNode> roots = new ArrayList<>();
        for (SysDocNode node : nodes) {
            if (node.getParentId() == null || !nodeMap.containsKey(node.getParentId())) {
                roots.add(node);
            } else {
                nodeMap.get(node.getParentId()).getChildren().add(node);
            }
        }
        roots = reshapeWorkshopTree(userDeptId, restrictWorkshopNodes, roots);
        fillCompletionProgress(flattenTree(roots), normalizedModuleType);
        return roots;
    }

    private List<SysDocNode> flattenTree(List<SysDocNode> roots) {
        List<SysDocNode> nodes = new ArrayList<>();
        for (SysDocNode root : roots) {
            nodes.add(root);
            nodes.addAll(flattenTree(root.getChildren()));
        }
        return nodes;
    }

    private List<SysDocNode> reshapeWorkshopTree(Long userDeptId, boolean restrictWorkshopNodes, List<SysDocNode> roots) {
        if (!restrictWorkshopNodes) {
            return roots;
        }
        return pruneWorkshopTree(roots, userDeptId, WorkshopScopeResolution.shared());
    }

    private List<SysDocNode> pruneWorkshopTree(List<SysDocNode> nodes, Long workshopDeptId,
                                               WorkshopScopeResolution inheritedScope) {
        List<SysDocNode> result = new ArrayList<>();
        for (SysDocNode node : nodes) {
            WorkshopScopeResolution scope = inheritedScope.with(node.getWorkshopDeptId());
            if (!scope.valid()) {
                continue;
            }
            if (scope.workshopDeptId() != null && !Objects.equals(scope.workshopDeptId(), workshopDeptId)) {
                continue;
            }
            node.setChildren(pruneWorkshopTree(node.getChildren(), workshopDeptId, scope));
            result.add(node);
        }
        return result;
    }

    @Transactional
    public SysDocNode createFolderNode(Long userId, Long userDeptId, boolean superAdmin, DocNodeRequest request) {
        NodePlacement placement = resolvePlacement(userId, userDeptId, superAdmin, request.sectionDeptId(), request.parentId(), true, request.moduleType());
        orgAssignmentService.lockDeptReference(placement.sectionDeptId());
        String moduleType = placement.moduleType();
        SysDocNode node = new SysDocNode();
        node.setSectionDeptId(placement.sectionDeptId());
        node.setModuleType(moduleType);
        node.setParentId(placement.parentId());
        node.setNodeType("FOLDER");
        node.setNodeName(requiredText(request.nodeName(), "请输入文件夹名称"));
        node.setDocYear(resolveFolderDocYear(request.parentId(), request.docYear()));
        node.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        node.setLevel(placement.level());
        node.setWorkshopDeptId(resolveFolderWorkshopDeptId(placement, request.workshopDeptId()));
        applyCompletionProgress(node, request, moduleType);
        node.setWorkshopUploadEnabled(0);
        node.setCreatedBy(userId);
        node.setCreatedAt(LocalDateTime.now());
        node.setUpdatedAt(LocalDateTime.now());
        node.setDeleted(0);
        nodeMapper.insert(node);
        replaceNodeWorkshopScopes(node.getId(), List.of());
        return node;
    }

    @Transactional
    public SysDocNode createFileNode(Long userId, Long userDeptId, boolean superAdmin, DocNodeRequest request) {
        if (request.parentId() == null) {
            throw new BusinessException("只能在文件夹下新建文件");
        }
        NodePlacement placement = resolveFilePlacement(userId, userDeptId, superAdmin, request);
        SysDocItem item = new SysDocItem();
        item.setSectionDeptId(placement.sectionDeptId());
        item.setModuleType(placement.moduleType());
        item.setItemName(requiredText(request.nodeName(), "请输入文件名称"));
        item.setBusinessType("ISSUED");
        item.setSubmitterMode("SINGLE");
        item.setFileType(normalizeFileType(request.fileType()));
        item.setDocYear(resolveFileDocYear(request.parentId(), request.docYear()));
        item.setContentHtml(request.contentHtml() == null ? "" : request.contentHtml());
        item.setAttachmentEnabled(0);
        item.setWorkshopUploadEnabled(0);
        item.setUploadDeadline(null);
        item.setVisibilityScope("ALL");
        item.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        item.setCreatedBy(userId);
        item.setCreatedAt(LocalDateTime.now());
        item.setUpdatedAt(LocalDateTime.now());
        item.setDeleted(0);
        itemMapper.insert(item);

        SysDocNode node = new SysDocNode();
        node.setSectionDeptId(placement.sectionDeptId());
        node.setModuleType(placement.moduleType());
        node.setParentId(placement.parentId());
        node.setNodeType("FILE");
        node.setNodeName(item.getItemName());
        node.setItemId(item.getId());
        node.setDocYear(item.getDocYear());
        node.setSortOrder(item.getSortOrder());
        node.setLevel(placement.level());
        node.setWorkshopDeptId(placement.workshopDeptId());
        node.setCreatedBy(userId);
        node.setCreatedAt(LocalDateTime.now());
        node.setUpdatedAt(LocalDateTime.now());
        node.setDeleted(0);
        nodeMapper.insert(node);
        return node;
    }

    @Transactional
    public SysDocNode createFileNodeWithMainFile(Long userId, Long userDeptId, boolean superAdmin,
                                                 DocNodeRequest request, MultipartFile file) {
        if (request.parentId() == null) {
            throw new BusinessException("只能在文件夹下新建文件");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请上传文件");
        }
        String original = file.getOriginalFilename() == null || file.getOriginalFilename().trim().isBlank()
                ? "未命名文件"
                : file.getOriginalFilename().trim();
        NodePlacement placement = resolveFilePlacement(userId, userDeptId, superAdmin, request);
        String itemName = requiredText(request.nodeName(), "请输入文件名称");
        Integer docYear = resolveFileDocYear(request.parentId(), request.docYear());
        String extension = extension(original);
        validateAllowedUploadExtension(extension);
        String objectName = "doc-items/" + LocalDate.now() + "/" + UUID.randomUUID()
                + (extension.isBlank() ? "" : "." + extension);
        StoredObject stored = storageService.upload(file, objectName);

        SysDocItem item = new SysDocItem();
        item.setSectionDeptId(placement.sectionDeptId());
        item.setModuleType(placement.moduleType());
        item.setItemName(itemName);
        item.setBusinessType("ISSUED");
        item.setSubmitterMode("SINGLE");
        item.setFileType(inferFileTypeFromFilename(original));
        item.setDocYear(docYear);
        item.setContentHtml("");
        item.setAttachmentEnabled(0);
        item.setWorkshopUploadEnabled(0);
        item.setUploadDeadline(null);
        item.setVisibilityScope("ALL");
        item.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        item.setCreatedBy(userId);
        item.setCreatedAt(LocalDateTime.now());
        item.setUpdatedAt(LocalDateTime.now());
        item.setDeleted(0);
        itemMapper.insert(item);

        SysDocNode node = new SysDocNode();
        node.setSectionDeptId(placement.sectionDeptId());
        node.setModuleType(placement.moduleType());
        node.setParentId(placement.parentId());
        node.setNodeType("FILE");
        node.setNodeName(item.getItemName());
        node.setItemId(item.getId());
        node.setDocYear(item.getDocYear());
        node.setSortOrder(item.getSortOrder());
        node.setLevel(placement.level());
        node.setWorkshopDeptId(placement.workshopDeptId());
        node.setCreatedBy(userId);
        node.setCreatedAt(LocalDateTime.now());
        node.setUpdatedAt(LocalDateTime.now());
        node.setDeleted(0);
        nodeMapper.insert(node);
        saveItemAttachmentFromStored(userId, item.getId(), original, extension, stored);
        return node;
    }

    @Transactional
    public SysDocNode updateNode(Long userDeptId, boolean superAdmin, Long id, DocNodeRequest request) {
        SysDocNode node = requireNode(id);
        requireManageNode(userDeptId, superAdmin, node);
        node.setNodeName(requiredText(request.nodeName(), "请输入名称"));
        node.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        if ("FILE".equalsIgnoreCase(node.getNodeType())) {
            node.setDocYear(requiredDocYear(request.docYear(), "请选择文件年份"));
        } else {
            node.setDocYear(request.docYear() == null ? node.getDocYear() : requiredDocYear(request.docYear(), "请选择资料年份"));
            updateFolderWorkshopDeptId(node, request.workshopDeptId());
            applyCompletionProgress(node, request, normalizeModuleType(node.getModuleType()));
            node.setWorkshopUploadEnabled(0);
            replaceNodeWorkshopScopes(node.getId(), List.of());
        }
        node.setUpdatedAt(LocalDateTime.now());
        nodeMapper.updateById(node);
        if ("FILE".equalsIgnoreCase(node.getNodeType()) && node.getItemId() != null) {
            SysDocItem item = requireItem(node.getItemId());
            String moduleType = normalizeModuleType(node.getModuleType());
            item.setItemName(node.getNodeName());
            item.setSortOrder(node.getSortOrder());
            item.setModuleType(moduleType);
            item.setBusinessType("ISSUED");
            item.setSubmitterMode("SINGLE");
            item.setFileType(normalizeFileType(request.fileType()));
            item.setDocYear(node.getDocYear());
            if (request.contentHtml() != null) {
                item.setContentHtml(request.contentHtml());
            }
            item.setAttachmentEnabled(0);
            item.setWorkshopUploadEnabled(0);
            item.setUploadDeadline(null);
            item.setVisibilityScope("ALL");
            item.setUpdatedAt(LocalDateTime.now());
            itemMapper.updateById(item);
        }
        return node;
    }

    @Transactional
    public SysDocNode updateNodeWithMainFile(Long userId, Long userDeptId, boolean superAdmin,
                                             Long id, DocNodeRequest request, MultipartFile file) {
        SysDocNode node = updateNode(userDeptId, superAdmin, id, request);
        if (file == null || file.isEmpty()) {
            return node;
        }
        if (!"FILE".equalsIgnoreCase(node.getNodeType()) || node.getItemId() == null) {
            throw new BusinessException("只有文件可以上传附件");
        }
        SysDocItem item = requireItem(node.getItemId());
        ensureCanUploadBodyAttachment(item.getId(), 1);
        saveItemAttachment(userId, item.getId(), file);
        String original = file.getOriginalFilename() == null || file.getOriginalFilename().trim().isBlank()
                ? "未命名文件"
                : file.getOriginalFilename().trim();
        item.setFileType(inferFileTypeFromFilename(original));
        item.setUpdatedAt(LocalDateTime.now());
        itemMapper.updateById(item);
        node.setFileType(item.getFileType());
        return node;
    }

    @Transactional
    public void deleteNode(Long userDeptId, boolean superAdmin, Long id) {
        deleteNode(null, userDeptId, superAdmin, id);
    }

    @Transactional
    public void deleteNode(Long userId, Long userDeptId, boolean superAdmin, Long id) {
        SysDocNode node = requireNode(id);
        requireManageNode(userDeptId, superAdmin, node);
        if ("FOLDER".equalsIgnoreCase(node.getNodeType()) && hasUndeletedDescendant(node)) {
            throw new BusinessException("文件夹下存在未删除内容，无法删除");
        }
        if ("FILE".equalsIgnoreCase(node.getNodeType()) && node.getItemId() != null) {
            itemMapper.deleteById(node.getItemId());
            nodeMapper.softDeleteFileNode(id, userId, LocalDateTime.now());
            return;
        }
        nodeMapper.deleteById(id);
    }

    public List<DocRecycleBinItem> recycleBinItems(Long userDeptId, boolean superAdmin, Long sectionDeptId) {
        return recycleBinItems(userDeptId, superAdmin, sectionDeptId, MODULE_INTERNAL);
    }

    public List<DocRecycleBinItem> recycleBinItems(Long userDeptId, boolean superAdmin, Long sectionDeptId, String moduleType) {
        requireManageSection(userDeptId, superAdmin, sectionDeptId);
        return nodeMapper.selectRecycleBinItems(sectionDeptId, normalizeModuleType(moduleType));
    }

    @Transactional
    public void restoreNode(Long userDeptId, boolean superAdmin, Long id, Long targetParentId) {
        if (targetParentId == null) {
            throw new BusinessException("请选择恢复目录");
        }
        SysDocNode node = nodeMapper.selectIncludingDeleted(id);
        if (node == null || !"FILE".equalsIgnoreCase(node.getNodeType()) || !Objects.equals(node.getDeleted(), 1)) {
            throw new BusinessException("文件不在回收站");
        }
        requireManageSection(userDeptId, superAdmin, node.getSectionDeptId());
        SysDocNode target = requireNode(targetParentId);
        if (!"FOLDER".equalsIgnoreCase(target.getNodeType())) {
            throw new BusinessException("请选择文件夹作为恢复目录");
        }
        if (!Objects.equals(target.getSectionDeptId(), node.getSectionDeptId())) {
            throw new BusinessException("恢复目录不属于原科室");
        }
        if (!normalizeModuleType(target.getModuleType()).equals(normalizeModuleType(node.getModuleType()))) {
            throw new BusinessException("恢复目录不属于原模块");
        }
        Long sameNameCount = Objects.requireNonNullElse(nodeMapper.selectCount(new LambdaQueryWrapper<SysDocNode>()
                .eq(SysDocNode::getSectionDeptId, node.getSectionDeptId())
                .eq(SysDocNode::getParentId, targetParentId)
                .eq(SysDocNode::getNodeName, node.getNodeName())
                .eq(SysDocNode::getNodeType, "FILE")
                .eq(SysDocNode::getDeleted, 0)), 0L);
        if (sameNameCount > 0) {
            throw new BusinessException("目标目录下已存在同名文件，请选择其他目录或先处理同名文件");
        }
        int level = target.getLevel() == null ? 2 : target.getLevel() + 1;
        if (level > 5) {
            throw new BusinessException("目录层级最多支持五层");
        }
        WorkshopScopeResolution targetScope = resolveNodeWorkshopScope(target);
        if (!targetScope.valid()) {
            throw new BusinessException("目标目录车间范围冲突");
        }
        nodeMapper.restoreFileNode(id, targetParentId, level, targetScope.workshopDeptId());
        if (node.getItemId() != null) {
            itemMapper.restoreById(node.getItemId());
        }
    }

    @Transactional
    public SysDocCategory createCategory(Long userId, Long userDeptId, boolean superAdmin, SysDocCategory request) {
        requireManageSection(userDeptId, superAdmin, request.getSectionDeptId());
        orgAssignmentService.lockDeptReference(request.getSectionDeptId());
        SysDocCategory category = new SysDocCategory();
        category.setSectionDeptId(request.getSectionDeptId());
        category.setCategoryName(requiredText(request.getCategoryName(), "请输入二级菜单名称"));
        category.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        category.setCreatedBy(userId);
        category.setCreatedAt(LocalDateTime.now());
        category.setUpdatedAt(LocalDateTime.now());
        category.setDeleted(0);
        categoryMapper.insert(category);
        return category;
    }

    public SysDocCategory updateCategory(Long userDeptId, boolean superAdmin, Long id, SysDocCategory request) {
        SysDocCategory existing = requireCategory(id);
        requireManageSection(userDeptId, superAdmin, existing.getSectionDeptId());
        existing.setCategoryName(requiredText(request.getCategoryName(), "请输入二级菜单名称"));
        existing.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        existing.setUpdatedAt(LocalDateTime.now());
        categoryMapper.updateById(existing);
        return existing;
    }

    public void deleteCategory(Long userDeptId, boolean superAdmin, Long id) {
        SysDocCategory existing = requireCategory(id);
        requireManageSection(userDeptId, superAdmin, existing.getSectionDeptId());
        categoryMapper.deleteById(id);
    }

    public List<SysDocItem> items(Long categoryId) {
        requireCategory(categoryId);
        List<SysDocItem> items = itemMapper.selectList(new LambdaQueryWrapper<SysDocItem>()
                .eq(SysDocItem::getCategoryId, categoryId)
                .eq(SysDocItem::getDeleted, 0)
                .orderByAsc(SysDocItem::getSortOrder)
                .orderByAsc(SysDocItem::getId));
        return items;
    }

    public List<SysDocItem> items(Long userId, Long userDeptId, boolean superAdmin, Long categoryId) {
        return items(categoryId).stream()
                .filter(item -> canViewItem(userDeptId, superAdmin, item))
                .toList();
    }

    private boolean canViewItem(Long userDeptId, boolean superAdmin, SysDocItem item) {
        try {
            requireItemVisible(userDeptId, superAdmin, item);
            return true;
        } catch (BusinessException ignored) {
            return false;
        }
    }

    public SysDocItem item(Long id) {
        SysDocItem item = requireItem(id);
        fillItemInfo(List.of(item));
        fillItemWorkshopScopes(List.of(item));
        item.setRequirements(List.of());
        item.setIssuedAttachments(itemAttachments(item.getId()));
        return item;
    }

    public SysDocItem item(Long userId, Long userDeptId, boolean superAdmin, Long id) {
        SysDocItem item = item(id);
        requireItemVisible(userDeptId, superAdmin, item);
        return item;
    }

    @Transactional
    public SysDocItem createItem(Long userId, Long userDeptId, boolean superAdmin, SysDocItem request) {
        SysDocCategory category = requireCategory(request.getCategoryId());
        requireManageSection(userDeptId, superAdmin, category.getSectionDeptId());
        SysDocItem item = new SysDocItem();
        item.setCategoryId(category.getId());
        item.setSectionDeptId(category.getSectionDeptId());
        item.setModuleType(normalizeModuleType(request.getModuleType()));
        applyItemRequest(item, request);
        item.setCreatedBy(userId);
        item.setCreatedAt(LocalDateTime.now());
        item.setUpdatedAt(LocalDateTime.now());
        item.setDeleted(0);
        itemMapper.insert(item);
        replaceWorkshopScopes(item.getId(), request.getVisibleWorkshopIds());
        if ("UPLOAD".equals(item.getBusinessType())) {
            replaceRequirements(item.getId(), requirementRequests(request.getRequirements()));
        }
        return item;
    }

    @Transactional
    public SysDocItem updateItem(Long userDeptId, boolean superAdmin, Long id, SysDocItem request) {
        SysDocItem item = requireItem(id);
        requireManageSection(userDeptId, superAdmin, itemSectionDeptId(item));
        applyItemRequest(item, request);
        item.setUpdatedAt(LocalDateTime.now());
        itemMapper.updateById(item);
        replaceWorkshopScopes(item.getId(), request.getVisibleWorkshopIds());
        if ("UPLOAD".equals(item.getBusinessType())) {
            replaceRequirements(item.getId(), requirementRequests(request.getRequirements()));
        } else {
            deleteRequirements(item.getId());
        }
        return item;
    }

    public void deleteItem(Long userDeptId, boolean superAdmin, Long id) {
        SysDocItem item = requireItem(id);
        requireManageSection(userDeptId, superAdmin, itemSectionDeptId(item));
        itemMapper.deleteById(id);
    }

    @Transactional
    public SysDocSubmission submit(Long userId, Long userDeptId, Long itemId, String valuesJson, List<MultipartFile> files) {
        return submit(userId, userDeptId, false, itemId, valuesJson, null, files);
    }

    @Transactional
    public SysDocSubmission submit(Long userId, Long userDeptId, Long itemId, String valuesJson, List<Long> requirementIds, List<MultipartFile> files) {
        return submit(userId, userDeptId, false, itemId, valuesJson, requirementIds, files);
    }

    @Transactional
    public SysDocSubmission submit(Long userId, Long userDeptId, boolean superAdmin, Long itemId, String valuesJson, List<Long> requirementIds, List<MultipartFile> files) {
        SysDocItem item = requireItem(itemId);
        SysDocCategory category = item.getCategoryId() == null ? null : requireCategory(item.getCategoryId());
        Long sectionDeptId = itemSectionDeptId(item, category);
        if (userDeptId != null) {
            orgAssignmentService.lockDeptReference(userDeptId);
        }
        SysDept submitterDept = submitterDept(userDeptId);
        List<MultipartFile> uploadFiles = files == null ? List.of() : files.stream()
                .filter(file -> file != null && !file.isEmpty())
                .toList();
        if (!isUploadItem(item)) {
            throw new BusinessException("该文件不是上传任务");
        }
        requireItemVisible(userDeptId, superAdmin, item);
        if (!Objects.equals(item.getWorkshopUploadEnabled(), 1) && !Objects.equals(item.getAttachmentEnabled(), 1)) {
            throw new BusinessException("该文件未开启车间上传");
        }
        if (item.getUploadDeadline() != null && LocalDateTime.now().isAfter(item.getUploadDeadline())) {
            throw new BusinessException("已超过上传截止时间");
        }
        if (uploadFiles.isEmpty()) {
            throw new BusinessException("请上传附件");
        }
        List<SysDocUploadRequirement> requirements = requirements(item.getId());
        List<Long> normalizedRequirementIds = normalizeSubmissionRequirementIds(requirements, requirementIds, uploadFiles);
        Long submitterDeptId = submitterDept == null ? null : submitterDept.getId();
        requireSubmissionOpen(userId, submitterDeptId, item);

        SysDocSubmission submission = new SysDocSubmission();
        submission.setItemId(item.getId());
        submission.setCategoryId(category == null ? null : category.getId());
        submission.setSectionDeptId(sectionDeptId);
        submission.setWorkshopDeptId(submitterDept != null && isWorkshop(submitterDept) ? submitterDept.getId() : null);
        submission.setSubmitterDeptId(submitterDeptId);
        submission.setUploadUserId(userId);
        submission.setSubmittedAt(LocalDateTime.now());
        submission.setDeleted(0);
        submissionMapper.insert(submission);

        for (int i = 0; i < uploadFiles.size(); i++) {
            saveAttachment(userId, submission.getId(), normalizedRequirementIds.get(i), uploadFiles.get(i));
        }
        return detail(userId, userDeptId, superAdmin, submission.getId());
    }

    public List<SysDocSubmission> submissions(Long userId, Long userDeptId, boolean superAdmin, Long categoryId) {
        SysDocCategory category = requireCategory(categoryId);
        boolean sectionManager = canManageSection(userDeptId, superAdmin, category.getSectionDeptId());
        LambdaQueryWrapper<SysDocSubmission> wrapper = new LambdaQueryWrapper<SysDocSubmission>()
                .eq(SysDocSubmission::getCategoryId, categoryId)
                .eq(SysDocSubmission::getDeleted, 0)
                .orderByDesc(SysDocSubmission::getSubmittedAt);
        if (!superAdmin && !sectionManager) {
            if (userDeptId == null) {
                wrapper.eq(SysDocSubmission::getUploadUserId, userId);
            } else {
                wrapper.eq(SysDocSubmission::getSubmitterDeptId, userDeptId);
            }
        }
        List<SysDocSubmission> result = submissionMapper.selectList(wrapper).stream()
                .filter(submission -> canViewSubmissionInList(userId, userDeptId, superAdmin, submission))
                .toList();
        fillSubmissionInfo(result);
        result.forEach(submission -> fillSubmissionAccess(userId, userDeptId, superAdmin, submission, null));
        return result;
    }

    public List<SysDocSubmission> itemSubmissions(Long userId, Long userDeptId, boolean superAdmin, Long itemId) {
        SysDocItem item = requireItem(itemId);
        requireItemVisible(userDeptId, superAdmin, item);
        boolean sectionManager = canManageSection(userDeptId, superAdmin, itemSectionDeptId(item));
        LambdaQueryWrapper<SysDocSubmission> wrapper = new LambdaQueryWrapper<SysDocSubmission>()
                .eq(SysDocSubmission::getItemId, itemId)
                .eq(SysDocSubmission::getDeleted, 0)
                .orderByDesc(SysDocSubmission::getSubmittedAt);
        if (!superAdmin && !sectionManager) {
            if (userDeptId == null) {
                wrapper.eq(SysDocSubmission::getUploadUserId, userId);
            } else if (isDeptAdmin(userId) || isSingleSubmitterMode(item)) {
                wrapper.eq(SysDocSubmission::getSubmitterDeptId, userDeptId);
            } else {
                wrapper.eq(SysDocSubmission::getUploadUserId, userId);
            }
        }
        List<SysDocSubmission> result = submissionMapper.selectList(wrapper);
        fillSubmissionInfo(result);
        result.forEach(submission -> fillSubmissionAccess(userId, userDeptId, superAdmin, submission, item));
        return result;
    }

    public SysDocSubmission mySubmission(Long userId, Long userDeptId, boolean superAdmin, Long itemId) {
        SysDocItem item = requireItem(itemId);
        requireItemVisible(userDeptId, superAdmin, item);
        LambdaQueryWrapper<SysDocSubmission> wrapper = new LambdaQueryWrapper<SysDocSubmission>()
                .eq(SysDocSubmission::getItemId, itemId)
                .eq(SysDocSubmission::getDeleted, 0)
                .orderByDesc(SysDocSubmission::getSubmittedAt)
                .last("LIMIT 1");
        if (isSingleSubmitterMode(item) && userDeptId != null) {
            wrapper.eq(SysDocSubmission::getSubmitterDeptId, userDeptId);
        } else {
            wrapper.eq(SysDocSubmission::getUploadUserId, userId);
        }
        SysDocSubmission submission = submissionMapper.selectOne(wrapper);
        if (submission == null) {
            return null;
        }
        requireSubmissionVisible(userId, userDeptId, superAdmin, submission);
        fillSubmissionInfo(List.of(submission));
        fillSubmissionAccess(userId, userDeptId, superAdmin, submission, item);
        return submission;
    }

    public SysDocSubmission detail(Long userId, Long userDeptId, boolean superAdmin, Long submissionId) {
        SysDocSubmission submission = submissionMapper.selectById(submissionId);
        if (submission == null || Objects.equals(submission.getDeleted(), 1)) {
            throw new BusinessException("上传记录不存在");
        }
        requireSubmissionVisible(userId, userDeptId, superAdmin, submission);
        fillSubmissionInfo(List.of(submission));
        fillSubmissionAccess(userId, userDeptId, superAdmin, submission, null);
        return submission;
    }

    public SysDocAttachment requireAttachment(Long userId, Long userDeptId, boolean superAdmin, Long attachmentId) {
        SysDocAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || Objects.equals(attachment.getDeleted(), 1)) {
            throw new BusinessException("附件不存在");
        }
        SysDocSubmission submission = submissionMapper.selectById(attachment.getSubmissionId());
        if (submission == null || Objects.equals(submission.getDeleted(), 1)) {
            throw new BusinessException("上传记录不存在");
        }
        requireSubmissionVisible(userId, userDeptId, superAdmin, submission);
        requireSubmissionDownloadable(userId, userDeptId, superAdmin, submission);
        return attachment;
    }

    @Transactional
    public void deleteSubmission(Long userId, Long userDeptId, boolean superAdmin, Long submissionId) {
        SysDocSubmission submission = submissionMapper.selectById(submissionId);
        if (submission == null || Objects.equals(submission.getDeleted(), 1)) {
            throw new BusinessException("上传记录不存在");
        }
        if (!canDeleteSubmission(userId, userDeptId, superAdmin, submission, null)) {
            throw new BusinessException(403, "无权删除上传记录");
        }
        LocalDateTime now = LocalDateTime.now();
        submissionMapper.softDeleteById(submissionId, userId, now);
        attachmentMapper.softDeleteBySubmissionId(submissionId, userId, now);
    }

    @Transactional
    public List<SysDocItemAttachment> addItemAttachments(Long userId, Long userDeptId, boolean superAdmin, Long itemId, List<MultipartFile> files) {
        SysDocItem item = requireItem(itemId);
        requireManageItem(userDeptId, superAdmin, item);
        List<MultipartFile> uploadFiles = files == null ? List.of() : files.stream()
                .filter(file -> file != null && !file.isEmpty())
                .toList();
        if (uploadFiles.isEmpty()) {
            throw new BusinessException("请上传附件");
        }
        ensureCanUploadBodyAttachment(item.getId(), uploadFiles.size());
        for (MultipartFile file : uploadFiles) {
            saveItemAttachment(userId, item.getId(), file);
        }
        return itemAttachments(item.getId());
    }

    @Transactional
    public void deleteItemAttachment(Long userId, Long userDeptId, boolean superAdmin, Long attachmentId) {
        SysDocItemAttachment attachment = itemAttachmentMapper.selectById(attachmentId);
        if (attachment == null || Objects.equals(attachment.getDeleted(), 1)) {
            throw new BusinessException("附件不存在");
        }
        SysDocItem item = requireItem(attachment.getItemId());
        requireManageItem(userDeptId, superAdmin, item);
        itemAttachmentMapper.softDeleteById(attachmentId, userId, LocalDateTime.now());
    }

    public SysDocItemAttachment requireItemAttachment(Long attachmentId) {
        SysDocItemAttachment attachment = itemAttachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在");
        }
        requireItem(attachment.getItemId());
        return attachment;
    }

    public SysDocItemAttachment requireItemAttachment(Long userId, Long userDeptId, boolean superAdmin, Long attachmentId) {
        SysDocItemAttachment attachment = itemAttachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在");
        }
        SysDocItem item = requireItem(attachment.getItemId());
        requireItemVisible(userDeptId, superAdmin, item);
        return attachment;
    }

    public List<SysRepairProjectTemplate> repairProjectTemplates(Long userId, Long userDeptId, boolean superAdmin) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        return repairTemplateMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplate>()
                .eq(SysRepairProjectTemplate::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplate::getSortOrder)
                .orderByAsc(SysRepairProjectTemplate::getId));
    }

    @Transactional
    public SysRepairProjectTemplate saveRepairProjectTemplate(Long userId, Long userDeptId, boolean superAdmin, SysRepairProjectTemplate request) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        SysRepairProjectTemplate template = request.getId() == null ? new SysRepairProjectTemplate() : requireRepairTemplate(request.getId());
        template.setTemplateName(requiredText(request.getTemplateName(), "请输入模板名称"));
        Long sectionDeptId = request.getSectionDeptId() == null ? userDeptId : request.getSectionDeptId();
        orgAssignmentService.lockDeptReference(sectionDeptId);
        template.setSectionDeptId(sectionDeptId);
        template.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        template.setUpdatedAt(LocalDateTime.now());
        if (template.getId() == null) {
            template.setCreatedBy(userId);
            template.setCreatedAt(LocalDateTime.now());
            template.setDeleted(0);
            repairTemplateMapper.insert(template);
        } else {
            repairTemplateMapper.updateById(template);
        }
        return template;
    }

    @Transactional
    public void deleteRepairProjectTemplate(Long userId, Long userDeptId, boolean superAdmin, Long id) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        repairTemplateMapper.deleteById(id);
    }

    public List<SysRepairProjectTemplateItem> repairProjectTemplateItems(Long userId, Long userDeptId, boolean superAdmin, Long templateId) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        requireRepairTemplate(templateId);
        return repairTemplateItemMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplateItem>()
                .eq(SysRepairProjectTemplateItem::getTemplateId, templateId)
                .eq(SysRepairProjectTemplateItem::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplateItem::getSortOrder)
                .orderByAsc(SysRepairProjectTemplateItem::getId));
    }

    public List<SysRepairProjectTemplateItem> repairProjectTemplateItems(Long userId, Long userDeptId, boolean superAdmin) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        return repairTemplateItemMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplateItem>()
                .eq(SysRepairProjectTemplateItem::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplateItem::getSortOrder)
                .orderByAsc(SysRepairProjectTemplateItem::getId));
    }

    @Transactional
    public SysRepairProjectTemplateItem saveRepairProjectTemplateItem(Long userId, Long userDeptId, boolean superAdmin, Long templateId,
                                                                      SysRepairProjectTemplateItem request) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        requireRepairTemplate(templateId);
        SysRepairProjectTemplateItem item = request.getId() == null ? new SysRepairProjectTemplateItem() : requireRepairTemplateItem(request.getId());
        item.setTemplateId(templateId);
        item.setItemName(requiredText(request.getItemName(), "请输入资料项名称"));
        item.setFileType(normalizeFileType(request.getFileType()));
        item.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        item.setUpdatedAt(LocalDateTime.now());
        if (item.getId() == null) {
            item.setCreatedAt(LocalDateTime.now());
            item.setDeleted(0);
            repairTemplateItemMapper.insert(item);
        } else {
            repairTemplateItemMapper.updateById(item);
        }
        return item;
    }

    @Transactional
    public SysRepairProjectTemplateItem saveRepairProjectTemplateItem(Long userId, Long userDeptId, boolean superAdmin,
                                                                      SysRepairProjectTemplateItem request) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        Long templateId = resolveRepairTemplateLibraryId(userId, userDeptId, request);
        return saveRepairProjectTemplateItem(userId, userDeptId, superAdmin, templateId, request);
    }

    @Transactional
    public SysRepairProjectTemplateItem saveRepairProjectTemplateItemWithFile(Long userId, Long userDeptId, boolean superAdmin,
                                                                               Long templateId,
                                                                               SysRepairProjectTemplateItem request,
                                                                               MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请上传模板文件");
        }
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        requireRepairTemplate(templateId);
        String original = file.getOriginalFilename() == null || file.getOriginalFilename().trim().isBlank()
                ? "未命名文件"
                : file.getOriginalFilename().trim();
        String extension = extension(original);
        validateAllowedUploadExtension(extension);
        String objectName = "repair-templates/" + LocalDate.now() + "/" + UUID.randomUUID()
                + (extension.isBlank() ? "" : "." + extension);
        StoredObject stored = storageService.upload(file, objectName);
        SysRepairProjectTemplateItem item = request.getId() == null ? new SysRepairProjectTemplateItem() : requireRepairTemplateItem(request.getId());
        item.setTemplateId(templateId);
        item.setItemName(requiredText(request.getItemName(), "请输入资料项名称"));
        item.setFileType(inferFileTypeFromFilename(original));
        item.setOriginalFileName(original);
        item.setExtension(extension);
        item.setMimeType(stored.contentType());
        item.setFileSize(stored.size());
        item.setStorageBucket(stored.bucket());
        item.setStoragePath(stored.objectName());
        item.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        item.setUpdatedAt(LocalDateTime.now());
        if (item.getId() == null) {
            item.setCreatedAt(LocalDateTime.now());
            item.setDeleted(0);
            repairTemplateItemMapper.insert(item);
        } else {
            repairTemplateItemMapper.updateById(item);
        }
        return item;
    }

    @Transactional
    public SysRepairProjectTemplateItem saveRepairProjectTemplateItemWithFile(Long userId, Long userDeptId, boolean superAdmin,
                                                                               SysRepairProjectTemplateItem request,
                                                                               MultipartFile file) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        Long templateId = resolveRepairTemplateLibraryId(userId, userDeptId, request);
        return saveRepairProjectTemplateItemWithFile(userId, userDeptId, superAdmin, templateId, request, file);
    }

    @Transactional
    public void deleteRepairProjectTemplateItem(Long userId, Long userDeptId, boolean superAdmin, Long id) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        repairTemplateItemMapper.deleteById(id);
    }

    @Transactional
    public SysDocNode importRepairProjectTemplate(Long userId, Long userDeptId, boolean superAdmin, Long parentNodeId,
                                                  Long templateId, String projectFolderName, Integer docYear) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        SysDocNode parent = requireNode(parentNodeId);
        if (!isUnderRepairFolder(parent)) {
            throw new BusinessException("只能在房建大修目录下导入项目");
        }
        SysRepairProjectTemplate template = requireRepairTemplate(templateId);
        List<SysRepairProjectTemplateItem> templateItems = repairTemplateItemMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplateItem>()
                .eq(SysRepairProjectTemplateItem::getTemplateId, template.getId())
                .eq(SysRepairProjectTemplateItem::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplateItem::getSortOrder)
                .orderByAsc(SysRepairProjectTemplateItem::getId));
        if (templateItems.isEmpty()) {
            throw new BusinessException("模板未配置资料项");
        }
        Integer resolvedYear = requiredDocYear(docYear, "请选择文件年份");
        SysDocNode projectFolder = new SysDocNode();
        projectFolder.setSectionDeptId(parent.getSectionDeptId());
        projectFolder.setParentId(parent.getId());
        projectFolder.setNodeType("FOLDER");
        projectFolder.setNodeName(requiredText(projectFolderName, "请输入项目文件夹名称"));
        projectFolder.setDocYear(resolvedYear);
        projectFolder.setSortOrder(0);
        projectFolder.setLevel((parent.getLevel() == null ? 1 : parent.getLevel()) + 1);
        projectFolder.setCreatedBy(userId);
        projectFolder.setCreatedAt(LocalDateTime.now());
        projectFolder.setUpdatedAt(LocalDateTime.now());
        projectFolder.setDeleted(0);
        nodeMapper.insert(projectFolder);

        for (SysRepairProjectTemplateItem templateItem : templateItems) {
            SysDocItem item = new SysDocItem();
            item.setSectionDeptId(parent.getSectionDeptId());
            item.setModuleType(normalizeModuleType(parent.getModuleType()));
            item.setItemName(requiredText(templateItem.getItemName(), "请输入资料项名称"));
            item.setBusinessType("ISSUED");
            item.setSubmitterMode("SINGLE");
            item.setFileType(normalizeFileType(templateItem.getFileType()));
            item.setDocYear(resolvedYear);
            item.setContentHtml("");
            item.setAttachmentEnabled(0);
            item.setWorkshopUploadEnabled(0);
            item.setVisibilityScope("ALL");
            item.setSortOrder(templateItem.getSortOrder() == null ? 0 : templateItem.getSortOrder());
            item.setCreatedBy(userId);
            item.setCreatedAt(LocalDateTime.now());
            item.setUpdatedAt(LocalDateTime.now());
            item.setDeleted(0);
            itemMapper.insert(item);

            SysDocNode fileNode = new SysDocNode();
            fileNode.setSectionDeptId(parent.getSectionDeptId());
            fileNode.setParentId(projectFolder.getId());
            fileNode.setNodeType("FILE");
            fileNode.setNodeName(item.getItemName());
            fileNode.setItemId(item.getId());
            fileNode.setDocYear(resolvedYear);
            fileNode.setSortOrder(item.getSortOrder());
            fileNode.setLevel(projectFolder.getLevel() + 1);
            fileNode.setCreatedBy(userId);
            fileNode.setCreatedAt(LocalDateTime.now());
            fileNode.setUpdatedAt(LocalDateTime.now());
            fileNode.setDeleted(0);
            nodeMapper.insert(fileNode);
        }
        return projectFolder;
    }

    @Transactional
    public List<SysDocNode> importRepairTemplateFiles(Long userId, Long userDeptId, boolean superAdmin,
                                                      Long parentNodeId, List<Long> templateItemIds, Integer docYear) {
        requireRepairTemplateManage(userId, userDeptId, superAdmin);
        SysDocNode parent = requireNode(parentNodeId);
        if (!"FOLDER".equalsIgnoreCase(parent.getNodeType()) || !isRepairChildFolder(parent)) {
            throw new BusinessException("只能在房建大修子文件夹下导入模板文件");
        }
        requireManageSection(userDeptId, superAdmin, parent.getSectionDeptId());
        List<Long> ids = templateItemIds == null ? List.of() : templateItemIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            throw new BusinessException("请选择模板文件");
        }
        List<SysRepairProjectTemplateItem> templateItems = repairTemplateItemMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplateItem>()
                .in(SysRepairProjectTemplateItem::getId, ids)
                .eq(SysRepairProjectTemplateItem::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplateItem::getSortOrder)
                .orderByAsc(SysRepairProjectTemplateItem::getId));
        if (templateItems.isEmpty()) {
            throw new BusinessException("模板文件不存在");
        }
        Integer resolvedYear = requiredDocYear(docYear, "请选择文件年份");
        List<SysDocNode> importedNodes = new ArrayList<>();
        for (SysRepairProjectTemplateItem templateItem : templateItems) {
            if (templateItem.getStorageBucket() == null || templateItem.getStoragePath() == null) {
                throw new BusinessException("模板文件未上传主文件");
            }
            String original = templateItem.getOriginalFileName() == null || templateItem.getOriginalFileName().isBlank()
                    ? templateItem.getItemName()
                    : templateItem.getOriginalFileName();
            String extension = extension(original);
            validateAllowedUploadExtension(extension);
            byte[] bytes = readTemplateFile(templateItem);
            MultipartFile copyFile = new StoredMultipartFile("file", original, templateItem.getMimeType(), bytes);
            String objectName = "doc-items/" + LocalDate.now() + "/" + UUID.randomUUID()
                    + (extension.isBlank() ? "" : "." + extension);
            StoredObject stored = storageService.upload(copyFile, objectName);

            SysDocItem item = new SysDocItem();
            item.setSectionDeptId(parent.getSectionDeptId());
            item.setItemName(requiredText(templateItem.getItemName(), "请输入资料项名称"));
            item.setBusinessType("ISSUED");
            item.setSubmitterMode("SINGLE");
            item.setFileType(normalizeFileType(templateItem.getFileType()));
            item.setDocYear(resolvedYear);
            item.setContentHtml("");
            item.setAttachmentEnabled(0);
            item.setWorkshopUploadEnabled(0);
            item.setVisibilityScope("ALL");
            item.setSortOrder(templateItem.getSortOrder() == null ? 0 : templateItem.getSortOrder());
            item.setCreatedBy(userId);
            item.setCreatedAt(LocalDateTime.now());
            item.setUpdatedAt(LocalDateTime.now());
            item.setDeleted(0);
            itemMapper.insert(item);

            SysDocNode fileNode = new SysDocNode();
            fileNode.setSectionDeptId(parent.getSectionDeptId());
            fileNode.setModuleType(normalizeModuleType(parent.getModuleType()));
            fileNode.setParentId(parent.getId());
            fileNode.setNodeType("FILE");
            fileNode.setNodeName(item.getItemName());
            fileNode.setItemId(item.getId());
            fileNode.setDocYear(resolvedYear);
            fileNode.setSortOrder(item.getSortOrder());
            fileNode.setLevel((parent.getLevel() == null ? 1 : parent.getLevel()) + 1);
            fileNode.setCreatedBy(userId);
            fileNode.setCreatedAt(LocalDateTime.now());
            fileNode.setUpdatedAt(LocalDateTime.now());
            fileNode.setDeleted(0);
            nodeMapper.insert(fileNode);
            saveItemAttachmentFromStored(userId, item.getId(), original, extension, stored);
            importedNodes.add(fileNode);
        }
        return importedNodes;
    }

    private void applyItemRequest(SysDocItem item, SysDocItem request) {
        item.setItemName(requiredText(request.getItemName(), "请输入文件名称"));
        item.setModuleType(normalizeModuleType(item.getModuleType() == null ? request.getModuleType() : item.getModuleType()));
        String businessType = request.getBusinessType() == null
                ? (request.getAttachmentEnabled() != null && request.getAttachmentEnabled() == 1 ? "UPLOAD" : "ISSUED")
                : request.getBusinessType();
        item.setBusinessType(MODULE_RULES.equals(item.getModuleType()) ? "ISSUED" : normalizeBusinessType(businessType));
        item.setSubmitterMode("UPLOAD".equals(item.getBusinessType()) ? normalizeSubmitterMode(request.getSubmitterMode()) : "SINGLE");
        item.setFileType(normalizeFileType(request.getFileType()));
        item.setContentHtml(request.getContentHtml() == null ? "" : request.getContentHtml());
        item.setAttachmentEnabled("UPLOAD".equals(item.getBusinessType()) ? 1 : 0);
        item.setWorkshopUploadEnabled(request.getWorkshopUploadEnabled() == null ? item.getAttachmentEnabled() : request.getWorkshopUploadEnabled());
        item.setUploadDeadline(request.getUploadDeadline());
        item.setVisibilityScope(normalizeVisibilityScope(request.getVisibilityScope()));
        item.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
    }

    private void saveAttachment(Long userId, Long submissionId, Long requirementId, MultipartFile file) {
        String original = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
        String extension = extension(original);
        validateAllowedUploadExtension(extension);
        String objectName = "doc-submissions/" + LocalDate.now() + "/" + UUID.randomUUID()
                + (extension.isBlank() ? "" : "." + extension);
        StoredObject stored = storageService.upload(file, objectName);
        SysDocAttachment attachment = new SysDocAttachment();
        attachment.setSubmissionId(submissionId);
        attachment.setRequirementId(requirementId);
        attachment.setOriginalFileName(original);
        attachment.setExtension(extension);
        attachment.setMimeType(stored.contentType());
        attachment.setFileSize(stored.size());
        attachment.setStorageBucket(stored.bucket());
        attachment.setStoragePath(stored.objectName());
        attachment.setUploadedBy(userId);
        attachment.setCreatedAt(LocalDateTime.now());
        attachment.setDeleted(0);
        attachmentMapper.insert(attachment);
    }

    private void saveItemAttachment(Long userId, Long itemId, MultipartFile file) {
        String original = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
        String extension = extension(original);
        validateAllowedUploadExtension(extension);
        String objectName = "doc-items/" + LocalDate.now() + "/" + UUID.randomUUID()
                + (extension.isBlank() ? "" : "." + extension);
        StoredObject stored = storageService.upload(file, objectName);
        saveItemAttachmentFromStored(userId, itemId, original, extension, stored);
    }

    private void saveItemAttachmentFromStored(Long userId, Long itemId, String original, String extension, StoredObject stored) {
        SysDocItemAttachment attachment = new SysDocItemAttachment();
        attachment.setItemId(itemId);
        attachment.setOriginalFileName(original);
        attachment.setExtension(extension);
        attachment.setMimeType(stored.contentType());
        attachment.setFileSize(stored.size());
        attachment.setStorageBucket(stored.bucket());
        attachment.setStoragePath(stored.objectName());
        attachment.setUploadedBy(userId);
        attachment.setCreatedAt(LocalDateTime.now());
        attachment.setDeleted(0);
        itemAttachmentMapper.insert(attachment);
    }

    @Scheduled(cron = "${app.recycle-bin.cleanup-cron:0 30 2 * * *}")
    @Transactional
    public void purgeExpiredRecycleBin() {
        int retentionDays = recycleBinRetentionDays <= 0 ? 30 : recycleBinRetentionDays;
        purgeExpiredRecycleBin(LocalDateTime.now().minusDays(retentionDays));
    }

    @Transactional
    public int purgeExpiredRecycleBin(LocalDateTime cutoff) {
        List<SysDocNode> expiredNodes = nodeMapper.selectExpiredDeletedFileNodes(cutoff);
        for (SysDocNode node : expiredNodes) {
            if (node.getItemId() != null) {
                purgeItemStorageAndRows(node.getItemId());
            }
            nodeMapper.hardDeleteById(node.getId());
        }
        List<SysDocItemAttachment> expiredAttachments = itemAttachmentMapper.selectExpiredDeletedAttachments(cutoff);
        for (SysDocItemAttachment attachment : expiredAttachments) {
            removeStoredObject(attachment.getStorageBucket(), attachment.getStoragePath());
            itemAttachmentMapper.hardDeleteById(attachment.getId());
        }
        return expiredNodes.size() + expiredAttachments.size();
    }

    private byte[] readTemplateFile(SysRepairProjectTemplateItem templateItem) {
        try (InputStream inputStream = storageService.download(templateItem.getStorageBucket(), templateItem.getStoragePath())) {
            return inputStream.readAllBytes();
        } catch (IOException e) {
            throw new BusinessException("模板文件读取失败");
        }
    }

    private List<SysDocAttachment> attachments(Long submissionId) {
        List<SysDocAttachment> attachments = attachmentMapper.selectList(new LambdaQueryWrapper<SysDocAttachment>()
                .eq(SysDocAttachment::getSubmissionId, submissionId)
                .eq(SysDocAttachment::getDeleted, 0)
                .orderByAsc(SysDocAttachment::getId));
        fillAttachmentInfo(attachments);
        return attachments;
    }

    private List<SysDocItemAttachment> itemAttachments(Long itemId) {
        return itemAttachmentMapper.selectList(new LambdaQueryWrapper<SysDocItemAttachment>()
                .eq(SysDocItemAttachment::getItemId, itemId)
                .eq(SysDocItemAttachment::getDeleted, 0)
                .orderByAsc(SysDocItemAttachment::getCreatedAt)
                .orderByAsc(SysDocItemAttachment::getId));
    }

    private void ensureCanUploadBodyAttachment(Long itemId, int uploadFileCount) {
        if (uploadFileCount != 1) {
            throw new BusinessException("一次只能上传一个文件");
        }
        if (!itemAttachments(itemId).isEmpty()) {
            throw new BusinessException(BODY_ATTACHMENT_EXISTS_MESSAGE);
        }
    }

    private void purgeItemStorageAndRows(Long itemId) {
        for (SysDocItemAttachment attachment : itemAttachmentMapper.selectAllByItemIdIncludingDeleted(itemId)) {
            removeStoredObject(attachment.getStorageBucket(), attachment.getStoragePath());
        }
        for (SysDocAttachment attachment : attachmentMapper.selectAllByItemId(itemId)) {
            removeStoredObject(attachment.getStorageBucket(), attachment.getStoragePath());
        }
        itemAttachmentMapper.deletePhysicalByItemId(itemId);
        attachmentMapper.deletePhysicalByItemId(itemId);
        submissionMapper.deletePhysicalByItemId(itemId);
        requirementMapper.deletePhysicalByItemId(itemId);
        itemWorkshopScopeMapper.deletePhysicalByItemId(itemId);
        itemMapper.hardDeleteById(itemId);
    }

    private void removeStoredObject(String bucket, String storagePath) {
        if (bucket == null || bucket.isBlank() || storagePath == null || storagePath.isBlank()) {
            return;
        }
        storageService.remove(bucket, storagePath);
    }

    private void fillNodeWorkshopScopes(List<SysDocNode> nodes) {
        Set<Long> folderIds = nodes.stream()
                .filter(node -> "FOLDER".equalsIgnoreCase(node.getNodeType()) && node.getId() != null)
                .map(SysDocNode::getId)
                .collect(Collectors.toSet());
        if (folderIds.isEmpty()) {
            return;
        }
        Map<Long, List<Long>> scopeMap = Objects.requireNonNullElse(nodeWorkshopScopeMapper.selectList(new LambdaQueryWrapper<SysDocNodeWorkshopScope>()
                        .in(SysDocNodeWorkshopScope::getNodeId, folderIds)), List.<SysDocNodeWorkshopScope>of())
                .stream()
                .collect(Collectors.groupingBy(SysDocNodeWorkshopScope::getNodeId,
                        Collectors.mapping(SysDocNodeWorkshopScope::getWorkshopDeptId, Collectors.toList())));
        nodes.stream()
                .filter(node -> "FOLDER".equalsIgnoreCase(node.getNodeType()))
                .forEach(node -> node.setVisibleWorkshopIds(scopeMap.getOrDefault(node.getId(), List.of())));
    }

    private void fillNodeItemInfo(List<SysDocNode> nodes) {
        Set<Long> itemIds = nodes.stream()
                .filter(node -> "FILE".equalsIgnoreCase(node.getNodeType()) && node.getItemId() != null)
                .map(SysDocNode::getItemId)
                .collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return;
        }
        Map<Long, SysDocItem> itemMap = itemMapper.selectList(new LambdaQueryWrapper<SysDocItem>()
                        .in(SysDocItem::getId, itemIds)
                        .eq(SysDocItem::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDocItem::getId, Function.identity(), (a, b) -> a));
        Map<Long, List<Long>> scopeMap = itemWorkshopScopeMapper.selectList(new LambdaQueryWrapper<SysDocItemWorkshopScope>()
                        .in(SysDocItemWorkshopScope::getItemId, itemIds))
                .stream()
                .collect(Collectors.groupingBy(SysDocItemWorkshopScope::getItemId,
                        Collectors.mapping(SysDocItemWorkshopScope::getWorkshopDeptId, Collectors.toList())));
        for (SysDocNode node : nodes) {
            SysDocItem item = itemMap.get(node.getItemId());
            if (item == null) {
                continue;
            }
            node.setAttachmentEnabled(item.getAttachmentEnabled());
            node.setModuleType(normalizeModuleType(item.getModuleType()));
            node.setFileType(item.getFileType());
            node.setDocYear(item.getDocYear());
            node.setBusinessType(normalizeBusinessType(item));
            node.setSubmitterMode(normalizeSubmitterMode(item.getSubmitterMode()));
            node.setWorkshopUploadEnabled(normalizeWorkshopUploadEnabled(item));
            node.setUploadDeadline(item.getUploadDeadline());
            node.setVisibilityScope(normalizeVisibilityScope(item.getVisibilityScope()));
            node.setVisibleWorkshopIds(scopeMap.getOrDefault(item.getId(), List.of()));
        }
    }

    private Set<Long> uploadItemIdsWithRequirements(Iterable<SysDocItem> items) {
        Set<Long> uploadItemIds = new HashSet<>();
        for (SysDocItem item : items) {
            if ("UPLOAD".equalsIgnoreCase(normalizeBusinessType(item))) {
                uploadItemIds.add(item.getId());
            }
        }
        if (uploadItemIds.isEmpty()) {
            return Set.of();
        }
        List<SysDocUploadRequirement> requirements = Objects.requireNonNullElse(requirementMapper.selectList(new LambdaQueryWrapper<SysDocUploadRequirement>()
                        .in(SysDocUploadRequirement::getItemId, uploadItemIds)
                        .eq(SysDocUploadRequirement::getDeleted, 0)), List.of());
        return requirements
                .stream()
                .map(SysDocUploadRequirement::getItemId)
                .collect(Collectors.toSet());
    }

    private void fillItemCounts(List<SysDocItem> items) {
        for (SysDocItem item : items) {
            item.setSubmissionCount(Math.toIntExact(submissionMapper.selectCount(new LambdaQueryWrapper<SysDocSubmission>()
                    .eq(SysDocSubmission::getItemId, item.getId())
                    .eq(SysDocSubmission::getDeleted, 0))));
        }
    }

    private void fillItemInfo(List<SysDocItem> items) {
        if (items.isEmpty()) {
            return;
        }
        Map<Long, SysDocCategory> categoryMap = categoryMapper.selectList(new LambdaQueryWrapper<SysDocCategory>()
                        .eq(SysDocCategory::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDocCategory::getId, Function.identity(), (a, b) -> a));
        Map<Long, SysDept> deptMap = deptMapper.selectList(new LambdaQueryWrapper<SysDept>().eq(SysDept::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDept::getId, Function.identity(), (a, b) -> a));
        for (SysDocItem item : items) {
            item.setModuleType(normalizeModuleType(item.getModuleType()));
            item.setBusinessType(normalizeBusinessType(item));
            item.setSubmitterMode(normalizeSubmitterMode(item.getSubmitterMode()));
            item.setWorkshopUploadEnabled(normalizeWorkshopUploadEnabled(item));
            item.setVisibilityScope(normalizeVisibilityScope(item.getVisibilityScope()));
            SysDocCategory category = item.getCategoryId() == null ? null : categoryMap.get(item.getCategoryId());
            if (category != null) {
                item.setCategoryName(category.getCategoryName());
                item.setSectionDeptId(category.getSectionDeptId());
            }
            item.setSectionDeptName(name(deptMap.get(item.getSectionDeptId())));
        }
    }

    private void fillItemWorkshopScopes(List<SysDocItem> items) {
        Set<Long> itemIds = items.stream().map(SysDocItem::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return;
        }
        Map<Long, List<Long>> scopeMap = itemWorkshopScopeMapper.selectList(new LambdaQueryWrapper<SysDocItemWorkshopScope>()
                        .in(SysDocItemWorkshopScope::getItemId, itemIds))
                .stream()
                .collect(Collectors.groupingBy(SysDocItemWorkshopScope::getItemId,
                        Collectors.mapping(SysDocItemWorkshopScope::getWorkshopDeptId, Collectors.toList())));
        items.forEach(item -> item.setVisibleWorkshopIds(scopeMap.getOrDefault(item.getId(), List.of())));
    }

    private void fillSubmissionInfo(List<SysDocSubmission> submissions) {
        if (submissions.isEmpty()) {
            return;
        }
        Map<Long, SysDept> deptMap = deptMapper.selectList(new LambdaQueryWrapper<SysDept>().eq(SysDept::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDept::getId, Function.identity(), (a, b) -> a));
        Map<Long, SysUser> userMap = userMapper.selectList(new LambdaQueryWrapper<SysUser>().eq(SysUser::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysUser::getId, Function.identity(), (a, b) -> a));
        Map<Long, SysDocCategory> categoryMap = categoryMapper.selectList(new LambdaQueryWrapper<SysDocCategory>()
                        .eq(SysDocCategory::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDocCategory::getId, Function.identity(), (a, b) -> a));
        Map<Long, SysDocItem> itemMap = itemMapper.selectList(new LambdaQueryWrapper<SysDocItem>()
                        .eq(SysDocItem::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysDocItem::getId, Function.identity(), (a, b) -> a));
        for (SysDocSubmission submission : submissions) {
            submission.setSectionDeptName(name(deptMap.get(submission.getSectionDeptId())));
            submission.setWorkshopDeptName(name(deptMap.get(submission.getWorkshopDeptId())));
            Long submitterDeptId = submission.getSubmitterDeptId() == null ? submission.getWorkshopDeptId() : submission.getSubmitterDeptId();
            submission.setSubmitterDeptName(submitterDeptId == null ? "无所属组织" : name(deptMap.get(submitterDeptId)));
            submission.setCategoryName(categoryMap.get(submission.getCategoryId()) == null ? null : categoryMap.get(submission.getCategoryId()).getCategoryName());
            submission.setItemName(itemMap.get(submission.getItemId()) == null ? null : itemMap.get(submission.getItemId()).getItemName());
            SysUser user = userMap.get(submission.getUploadUserId());
            submission.setUploadUserName(user == null ? null : (user.getRealName() == null ? user.getUsername() : user.getRealName()));
            submission.setAttachmentCount(Math.toIntExact(attachmentMapper.selectCount(new LambdaQueryWrapper<SysDocAttachment>()
                    .eq(SysDocAttachment::getSubmissionId, submission.getId())
                    .eq(SysDocAttachment::getDeleted, 0))));
        }
    }

    private List<SysDocUploadRequirement> requirements(Long itemId) {
        return requirementMapper.selectList(new LambdaQueryWrapper<SysDocUploadRequirement>()
                .eq(SysDocUploadRequirement::getItemId, itemId)
                .eq(SysDocUploadRequirement::getDeleted, 0)
                .orderByAsc(SysDocUploadRequirement::getSortOrder)
                .orderByAsc(SysDocUploadRequirement::getId));
    }

    private List<DocUploadRequirementRequest> requirementRequests(List<SysDocUploadRequirement> requirements) {
        if (requirements == null) {
            return List.of();
        }
        return requirements.stream()
                .map(item -> new DocUploadRequirementRequest(item.getId(), item.getRequirementName(), item.getDescription(), item.getSortOrder()))
                .toList();
    }

    private void replaceRequirements(Long itemId, List<DocUploadRequirementRequest> requests) {
        deleteRequirements(itemId);
        List<DocUploadRequirementRequest> source = requests == null ? List.of() : requests.stream()
                .filter(request -> request != null && request.requirementName() != null && !request.requirementName().trim().isBlank())
                .toList();
        if (source.isEmpty()) {
            source = List.of(new DocUploadRequirementRequest(null, "附件", null, 0));
        }
        int index = 0;
        for (DocUploadRequirementRequest request : source) {
            SysDocUploadRequirement requirement = new SysDocUploadRequirement();
            requirement.setItemId(itemId);
            requirement.setRequirementName(requiredText(request.requirementName(), "请输入收集项名称"));
            requirement.setDescription(optionalText(request.description()));
            requirement.setSortOrder(request.sortOrder() == null ? index : request.sortOrder());
            requirement.setCreatedAt(LocalDateTime.now());
            requirement.setUpdatedAt(LocalDateTime.now());
            requirement.setDeleted(0);
            requirementMapper.insert(requirement);
            index++;
        }
    }

    private void deleteRequirements(Long itemId) {
        requirementMapper.delete(new LambdaQueryWrapper<SysDocUploadRequirement>()
                .eq(SysDocUploadRequirement::getItemId, itemId));
    }

    private List<DocUploadRequirementRequest> defaultRequirements(List<DocUploadRequirementRequest> requirements) {
        if (requirements != null && !requirements.isEmpty()) {
            return requirements;
        }
        return List.of(new DocUploadRequirementRequest(null, "附件", null, 0));
    }

    private void replaceWorkshopScopes(Long itemId, List<Long> workshopIds) {
        itemWorkshopScopeMapper.delete(new LambdaQueryWrapper<SysDocItemWorkshopScope>()
                .eq(SysDocItemWorkshopScope::getItemId, itemId));
        List<Long> normalizedIds = normalizeVisibleWorkshopIds(workshopIds);
        for (Long workshopId : normalizedIds) {
            requireWorkshopDept(workshopId);
            SysDocItemWorkshopScope scope = new SysDocItemWorkshopScope();
            scope.setItemId(itemId);
            scope.setWorkshopDeptId(workshopId);
            scope.setCreatedAt(LocalDateTime.now());
            itemWorkshopScopeMapper.insert(scope);
        }
    }

    private List<Long> normalizeVisibleWorkshopIds(List<Long> workshopIds) {
        if (workshopIds == null) {
            return List.of();
        }
        return workshopIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private String resolveVisibilityScope(List<Long> visibleWorkshopIds) {
        return normalizeVisibleWorkshopIds(visibleWorkshopIds).isEmpty() ? "ALL" : "SELECTED";
    }

    private String normalizeVisibilityScope(String visibilityScope) {
        if (visibilityScope == null || visibilityScope.trim().isBlank()) {
            return "ALL";
        }
        String normalized = visibilityScope.trim().toUpperCase(Locale.ROOT);
        return "SELECTED".equals(normalized) ? "SELECTED" : "ALL";
    }

    private Integer normalizeWorkshopUploadEnabled(SysDocItem item) {
        if (item.getWorkshopUploadEnabled() != null) {
            return item.getWorkshopUploadEnabled();
        }
        return "UPLOAD".equals(normalizeBusinessType(item)) || Objects.equals(item.getAttachmentEnabled(), 1) ? 1 : 0;
    }

    private boolean canViewItemNode(Long userDeptId, boolean superAdmin, SysDocNode node) {
        if (superAdmin || canManageSection(userDeptId, false, node.getSectionDeptId())) {
            return true;
        }
        if (!"SELECTED".equals(normalizeVisibilityScope(node.getVisibilityScope()))) {
            return true;
        }
        return userDeptId != null && node.getVisibleWorkshopIds() != null && node.getVisibleWorkshopIds().contains(userDeptId);
    }

    private void requireItemVisible(Long userDeptId, boolean superAdmin, SysDocItem item) {
        if ("UPLOAD".equalsIgnoreCase(normalizeBusinessType(item))) {
            throw new BusinessException("资料入口不存在");
        }
        Long sectionDeptId = itemSectionDeptId(item);
        requireSection(sectionDeptId);
        if (superAdmin || isSectionUser(userDeptId)) {
            return;
        }
        if (!isWorkshop(userDeptId)) {
            throw new BusinessException(403, "无权查看该文件");
        }
        List<SysDocNode> nodes = itemNodes(item.getId());
        if (nodes.stream().anyMatch(node -> MODULE_RULES.equals(normalizeModuleType(node.getModuleType())))) {
            return;
        }
        if (nodes.stream()
                .filter(node -> MODULE_INTERNAL.equals(normalizeModuleType(node.getModuleType())))
                .map(this::resolveNodeWorkshopScope)
                .anyMatch(scope -> scope.visibleTo(userDeptId))) {
            return;
        }
        throw new BusinessException(403, "无权查看该文件");
    }

    private void requireManageItem(Long userDeptId, boolean superAdmin, SysDocItem item) {
        requireSection(itemSectionDeptId(item));
        if (superAdmin || isSectionUser(userDeptId)) {
            return;
        }
        if (!isWorkshop(userDeptId)) {
            throw new BusinessException(403, "无权维护该文件");
        }
        List<SysDocNode> nodes = itemNodes(item.getId());
        if (nodes.stream().anyMatch(node -> MODULE_RULES.equals(normalizeModuleType(node.getModuleType())))) {
            throw new BusinessException(403, "车间用户对规章制度仅支持查看、预览和下载");
        }
        if (nodes.stream()
                .map(this::resolveNodeWorkshopScope)
                .anyMatch(scope -> scope.editableBy(userDeptId))) {
            return;
        }
        throw new BusinessException(403, "无权维护该文件");
    }

    private List<SysDocNode> itemNodes(Long itemId) {
        return Objects.requireNonNullElse(nodeMapper.selectList(new LambdaQueryWrapper<SysDocNode>()
                .eq(SysDocNode::getItemId, itemId)
                .eq(SysDocNode::getNodeType, "FILE")
                .eq(SysDocNode::getDeleted, 0)), List.of());
    }

    private WorkshopScopeResolution resolveNodeWorkshopScope(SysDocNode node) {
        WorkshopScopeResolution scope = WorkshopScopeResolution.shared().with(node.getWorkshopDeptId());
        SysDocNode current = node;
        Set<Long> visited = new HashSet<>();
        while (current.getParentId() != null && visited.add(current.getParentId())) {
            current = nodeMapper.selectById(current.getParentId());
            if (current == null) {
                break;
            }
            scope = scope.with(current.getWorkshopDeptId());
            if (!scope.valid()) {
                return scope;
            }
        }
        return scope;
    }

    private List<Long> normalizeSubmissionRequirementIds(List<SysDocUploadRequirement> requirements,
                                                         List<Long> requirementIds,
                                                         List<MultipartFile> uploadFiles) {
        if (requirements.isEmpty()) {
            throw new BusinessException("上传任务未配置收集项");
        }
        List<Long> requiredIds = requirements.stream().map(SysDocUploadRequirement::getId).toList();
        List<Long> submittedIds = requirementIds == null ? List.of() : requirementIds.stream()
                .filter(Objects::nonNull)
                .toList();
        if (submittedIds.isEmpty() && requiredIds.size() == 1 && uploadFiles.size() == 1) {
            return requiredIds;
        }
        if (submittedIds.size() != uploadFiles.size()) {
            throw new BusinessException("上传文件和收集项数量不一致");
        }
        Set<Long> requiredSet = Set.copyOf(requiredIds);
        Set<Long> submittedSet = Set.copyOf(submittedIds);
        if (submittedSet.size() != submittedIds.size() || !submittedSet.equals(requiredSet) || submittedIds.size() != requiredIds.size()) {
            throw new BusinessException("请按全部收集项上传附件");
        }
        return submittedIds;
    }

    private void requireSubmissionOpen(Long userId, Long submitterDeptId, SysDocItem item) {
        if (!isSingleSubmitterMode(item)) {
            return;
        }
        LambdaQueryWrapper<SysDocSubmission> wrapper = new LambdaQueryWrapper<SysDocSubmission>()
                .eq(SysDocSubmission::getItemId, item.getId())
                .eq(SysDocSubmission::getDeleted, 0);
        if (submitterDeptId == null) {
            wrapper.eq(SysDocSubmission::getUploadUserId, userId);
        } else {
            wrapper.eq(SysDocSubmission::getSubmitterDeptId, submitterDeptId);
        }
        Long submittedCount = Objects.requireNonNullElse(submissionMapper.selectCount(wrapper), 0L);
        if (submittedCount > 0) {
            throw new BusinessException("该车间已提交过该文件");
        }
    }

    private Set<Long> completedUploadItemIds(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId) {
        if (userId == null && userDeptId == null && !superAdmin) {
            return Set.of();
        }
        List<SysDocItem> uploadItems = itemMapper.selectList(new LambdaQueryWrapper<SysDocItem>()
                .eq(SysDocItem::getSectionDeptId, sectionDeptId)
                .eq(SysDocItem::getBusinessType, "UPLOAD")
                .eq(SysDocItem::getDeleted, 0));
        Set<Long> uploadItemIds = uploadItems.stream().map(SysDocItem::getId).collect(Collectors.toSet());
        if (uploadItemIds.isEmpty()) {
            return Set.of();
        }
        Map<Long, String> modeByItemId = uploadItems.stream()
                .collect(Collectors.toMap(SysDocItem::getId, item -> normalizeSubmitterMode(item.getSubmitterMode()), (a, b) -> a));
        LambdaQueryWrapper<SysDocSubmission> wrapper = new LambdaQueryWrapper<SysDocSubmission>()
                .in(SysDocSubmission::getItemId, uploadItemIds)
                .eq(SysDocSubmission::getDeleted, 0);
        if (!canManageSection(userDeptId, superAdmin, sectionDeptId)) {
            if (userDeptId == null) {
                wrapper.eq(SysDocSubmission::getUploadUserId, userId);
            } else {
                wrapper.and(query -> query.eq(SysDocSubmission::getSubmitterDeptId, userDeptId)
                        .or()
                        .eq(SysDocSubmission::getUploadUserId, userId));
            }
        }
        return submissionMapper.selectList(wrapper).stream()
                .filter(submission -> canCountCompletedSubmission(userId, userDeptId, superAdmin, sectionDeptId, modeByItemId, submission))
                .map(SysDocSubmission::getItemId)
                .collect(Collectors.toSet());
    }

    private boolean canCountCompletedSubmission(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId,
                                                Map<Long, String> modeByItemId, SysDocSubmission submission) {
        if (canManageSection(userDeptId, superAdmin, sectionDeptId)) {
            return true;
        }
        String mode = modeByItemId.getOrDefault(submission.getItemId(), "SINGLE");
        if ("SINGLE".equals(mode) && userDeptId != null) {
            return Objects.equals(userDeptId, submission.getSubmitterDeptId());
        }
        return Objects.equals(userId, submission.getUploadUserId());
    }

    private int[] fillUploadProgress(SysDocNode node, Set<Long> completedItemIds) {
        if ("FILE".equalsIgnoreCase(node.getNodeType())) {
            int taskCount = "UPLOAD".equalsIgnoreCase(node.getBusinessType()) && Boolean.TRUE.equals(node.getHasUploadRequirement()) ? 1 : 0;
            int completedCount = taskCount == 1 && completedItemIds.contains(node.getItemId()) ? 1 : 0;
            node.setUploadTaskCount(taskCount);
            node.setCompletedUploadTaskCount(completedCount);
            node.setProgressPercent(taskCount == 0 ? 0 : completedCount * 100 / taskCount);
            return new int[]{taskCount, completedCount};
        }
        int taskCount = 0;
        int completedCount = 0;
        for (SysDocNode child : node.getChildren()) {
            int[] childProgress = fillUploadProgress(child, completedItemIds);
            taskCount += childProgress[0];
            completedCount += childProgress[1];
        }
        node.setUploadTaskCount(taskCount);
        node.setCompletedUploadTaskCount(completedCount);
        node.setProgressPercent(taskCount == 0 ? 0 : completedCount * 100 / taskCount);
        return new int[]{taskCount, completedCount};
    }

    private void fillCompletionProgress(List<SysDocNode> nodes, String moduleType) {
        Map<Long, Integer> directFileCounts = nodes.stream()
                .filter(node -> "FILE".equalsIgnoreCase(node.getNodeType()))
                .filter(node -> node.getParentId() != null)
                .collect(Collectors.groupingBy(SysDocNode::getParentId, Collectors.summingInt(node -> 1)));
        for (SysDocNode node : nodes) {
            if (!"FOLDER".equalsIgnoreCase(node.getNodeType())) {
                continue;
            }
            int directFileCount = directFileCounts.getOrDefault(node.getId(), 0);
            node.setDirectFileCount(directFileCount);
            if (!MODULE_INTERNAL.equals(moduleType)
                    || !Objects.equals(node.getShowUploadProgress(), 1)
                    || node.getProgressTarget() == null
                    || node.getProgressTarget() <= 0) {
                node.setCompletionPercent(0);
                continue;
            }
            long percent = (long) directFileCount * 100 / node.getProgressTarget();
            node.setCompletionPercent((int) Math.min(percent, 100));
        }
    }

    private void applyCompletionProgress(SysDocNode node, DocNodeRequest request, String moduleType) {
        if (!MODULE_INTERNAL.equals(moduleType) || !Boolean.TRUE.equals(request.showUploadProgress())) {
            node.setShowUploadProgress(0);
            node.setProgressTarget(null);
            return;
        }
        if (request.progressTarget() == null || request.progressTarget() <= 0) {
            throw new BusinessException("请输入大于 0 的完成目标数");
        }
        node.setShowUploadProgress(1);
        node.setProgressTarget(request.progressTarget());
    }

    private void fillAttachmentInfo(List<SysDocAttachment> attachments) {
        if (attachments.isEmpty()) {
            return;
        }
        Set<Long> requirementIds = attachments.stream()
                .map(SysDocAttachment::getRequirementId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SysDocUploadRequirement> requirementMap = requirementIds.isEmpty() ? Map.of() : requirementMapper.selectList(new LambdaQueryWrapper<SysDocUploadRequirement>()
                        .in(SysDocUploadRequirement::getId, requirementIds))
                .stream().collect(Collectors.toMap(SysDocUploadRequirement::getId, Function.identity(), (a, b) -> a));
        Set<Long> userIds = attachments.stream()
                .map(SysDocAttachment::getUploadedBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SysUser> userMap = userIds.isEmpty() ? Map.of() : userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getId, userIds)
                        .eq(SysUser::getDeleted, 0))
                .stream().collect(Collectors.toMap(SysUser::getId, Function.identity(), (a, b) -> a));
        for (SysDocAttachment attachment : attachments) {
            SysDocUploadRequirement requirement = requirementMap.get(attachment.getRequirementId());
            attachment.setRequirementName(requirement == null ? null : requirement.getRequirementName());
            SysUser user = userMap.get(attachment.getUploadedBy());
            attachment.setUploadedByName(user == null ? null : displayName(user));
        }
    }

    private void fillSubmissionAccess(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission, SysDocItem item) {
        boolean downloadAllowed = canDownloadSubmission(userId, userDeptId, superAdmin, submission, item);
        submission.setOwnSubmission(Objects.equals(userId, submission.getUploadUserId()));
        submission.setDownloadAllowed(downloadAllowed);
        submission.setDeleteAllowed(canDeleteSubmission(userId, userDeptId, superAdmin, submission, item));
        submission.setAttachments(downloadAllowed ? attachments(submission.getId()) : List.of());
    }

    private void requireSubmissionVisible(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission) {
        if (canViewSubmission(userId, userDeptId, superAdmin, submission)) {
            return;
        }
        throw new BusinessException(403, "无权查看上传记录");
    }

    private boolean canViewSubmission(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission) {
        SysDocItem item = requireItem(submission.getItemId());
        requireItemVisible(userDeptId, superAdmin, item);
        Long submitterDeptId = submission.getSubmitterDeptId() == null ? submission.getWorkshopDeptId() : submission.getSubmitterDeptId();
        return superAdmin
                || Objects.equals(userId, submission.getUploadUserId())
                || Objects.equals(userDeptId, submission.getSectionDeptId())
                || isSingleSubmitterMode(item) && Objects.equals(userDeptId, submitterDeptId)
                || isDeptAdmin(userId) && Objects.equals(userDeptId, submitterDeptId);
    }

    private boolean canViewSubmissionInList(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission) {
        try {
            return canViewSubmission(userId, userDeptId, superAdmin, submission);
        } catch (BusinessException ignored) {
            return false;
        }
    }

    private void requireSubmissionDownloadable(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission) {
        if (!canDownloadSubmission(userId, userDeptId, superAdmin, submission, null)) {
            throw new BusinessException(403, "无权下载上传附件");
        }
    }

    private boolean canDownloadSubmission(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission, SysDocItem item) {
        SysDocItem resolvedItem = item == null ? requireItem(submission.getItemId()) : item;
        Long submitterDeptId = submission.getSubmitterDeptId() == null ? submission.getWorkshopDeptId() : submission.getSubmitterDeptId();
        return superAdmin
                || Objects.equals(userDeptId, submission.getSectionDeptId())
                || Objects.equals(userId, submission.getUploadUserId())
                || isSingleSubmitterMode(resolvedItem) && isDeptAdmin(userId) && Objects.equals(userDeptId, submitterDeptId);
    }

    private boolean canDeleteSubmission(Long userId, Long userDeptId, boolean superAdmin, SysDocSubmission submission, SysDocItem item) {
        SysDocItem resolvedItem = item == null ? requireItem(submission.getItemId()) : item;
        Long submitterDeptId = submission.getSubmitterDeptId() == null ? submission.getWorkshopDeptId() : submission.getSubmitterDeptId();
        if (superAdmin || Objects.equals(userDeptId, submission.getSectionDeptId())) {
            return true;
        }
        if (isSingleSubmitterMode(resolvedItem)) {
            return false;
        }
        return Objects.equals(userId, submission.getUploadUserId())
                || isDeptAdmin(userId) && Objects.equals(userDeptId, submitterDeptId);
    }

    private boolean isSingleSubmitterMode(SysDocItem item) {
        return "SINGLE".equals(normalizeSubmitterMode(item.getSubmitterMode()));
    }

    private boolean isDeptAdmin(Long userId) {
        Set<Long> adminUserIds = orgAssignmentService.adminUserIds();
        return userId != null && adminUserIds != null && adminUserIds.contains(userId);
    }

    private boolean canManageSection(Long userDeptId, boolean superAdmin, Long sectionDeptId) {
        return superAdmin || isSectionUser(userDeptId);
    }

    private void requireManageSection(Long userDeptId, boolean superAdmin, Long sectionDeptId) {
        requireSection(sectionDeptId);
        if (!canManageSection(userDeptId, superAdmin, sectionDeptId)) {
            throw new BusinessException(403, "只有科室用户或超级管理员可以维护资料");
        }
    }

    private void requireManageNode(Long userDeptId, boolean superAdmin, SysDocNode node) {
        requireSection(node.getSectionDeptId());
        if (canManageSection(userDeptId, superAdmin, node.getSectionDeptId())) {
            return;
        }
        if (MODULE_RULES.equals(normalizeModuleType(node.getModuleType())) && isWorkshop(userDeptId)) {
            throw new BusinessException(403, "车间用户对规章制度仅支持查看、预览和下载");
        }
        if ("FILE".equalsIgnoreCase(node.getNodeType())
                && resolveNodeWorkshopScope(node).editableBy(userDeptId)) {
            return;
        }
        throw new BusinessException(403, "无权维护该资料");
    }

    private NodePlacement resolvePlacement(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId, Long parentId,
                                           boolean rootFolderRequiresAdmin, String moduleType) {
        String normalizedModuleType = normalizeModuleType(moduleType);
        if (parentId == null) {
            if (rootFolderRequiresAdmin) {
                requireRootFolderManage(userId, userDeptId, superAdmin, sectionDeptId, normalizedModuleType);
            } else {
                requireSectionModule(sectionDeptId, normalizedModuleType);
                if (!canManageSection(userDeptId, superAdmin, sectionDeptId)) {
                    throw new BusinessException(403, "只能维护本科室资料");
                }
            }
            return new NodePlacement(sectionDeptId, null, 1, normalizedModuleType, null);
        }
        SysDocNode parent = requireNode(parentId);
        if (!"FOLDER".equalsIgnoreCase(parent.getNodeType())) {
            throw new BusinessException("只能在文件夹下新增内容");
        }
        requireManageSection(userDeptId, superAdmin, parent.getSectionDeptId());
        if (!Objects.equals(sectionDeptId, parent.getSectionDeptId())) {
            throw new BusinessException("父级目录不属于当前科室");
        }
        int level = parent.getLevel() == null ? 2 : parent.getLevel() + 1;
        if (level > 5) {
            throw new BusinessException("目录层级最多支持五层");
        }
        return new NodePlacement(parent.getSectionDeptId(), parent.getId(), level, normalizeModuleType(parent.getModuleType()), parent.getWorkshopDeptId());
    }

    private NodePlacement resolveFilePlacement(Long userId, Long userDeptId, boolean superAdmin, DocNodeRequest request) {
        SysDocNode parent = requireNode(request.parentId());
        if (!"FOLDER".equalsIgnoreCase(parent.getNodeType())) {
            throw new BusinessException("只能在文件夹下新增内容");
        }
        if (!Objects.equals(request.sectionDeptId(), parent.getSectionDeptId())) {
            throw new BusinessException("父级目录不属于当前科室");
        }
        if (canManageSection(userDeptId, superAdmin, parent.getSectionDeptId())) {
            int level = nextLevel(parent);
            return new NodePlacement(parent.getSectionDeptId(), parent.getId(), level, normalizeModuleType(parent.getModuleType()), parent.getWorkshopDeptId());
        }
        if (MODULE_INTERNAL.equals(normalizeModuleType(parent.getModuleType())) && isWorkshop(userDeptId)) {
            WorkshopScopeResolution scope = resolveNodeWorkshopScope(parent);
            if (!scope.editableBy(userDeptId)) {
                throw new BusinessException(403, "该文件夹未分配给当前车间");
            }
            return new NodePlacement(parent.getSectionDeptId(), parent.getId(), nextLevel(parent), MODULE_INTERNAL, userDeptId);
        }
        throw new BusinessException(403, "该文件夹未开放车间上传");
    }

    private Long resolveFolderWorkshopDeptId(NodePlacement placement, Long requestedWorkshopDeptId) {
        if (MODULE_RULES.equals(placement.moduleType())) {
            if (requestedWorkshopDeptId != null) {
                throw new BusinessException("规章制度目录不配置车间范围");
            }
            return null;
        }
        if (placement.workshopDeptId() != null) {
            if (requestedWorkshopDeptId != null
                    && !Objects.equals(placement.workshopDeptId(), requestedWorkshopDeptId)) {
                throw new BusinessException("子目录必须继承父目录车间范围");
            }
            return placement.workshopDeptId();
        }
        requireWorkshopDept(requestedWorkshopDeptId);
        return requestedWorkshopDeptId;
    }

    private void updateFolderWorkshopDeptId(SysDocNode node, Long requestedWorkshopDeptId) {
        String moduleType = normalizeModuleType(node.getModuleType());
        if (MODULE_RULES.equals(moduleType)) {
            if (requestedWorkshopDeptId != null) {
                throw new BusinessException("规章制度目录不配置车间范围");
            }
            return;
        }
        SysDocNode parent = node.getParentId() == null ? null : requireNode(node.getParentId());
        Long parentWorkshopDeptId = parent == null ? null : parent.getWorkshopDeptId();
        Long targetWorkshopDeptId = requestedWorkshopDeptId;
        if (parentWorkshopDeptId != null) {
            if (requestedWorkshopDeptId != null && !Objects.equals(parentWorkshopDeptId, requestedWorkshopDeptId)) {
                throw new BusinessException("子目录必须继承父目录车间范围");
            }
            targetWorkshopDeptId = parentWorkshopDeptId;
        }
        requireWorkshopDept(targetWorkshopDeptId);
        Long currentWorkshopDeptId = node.getWorkshopDeptId();
        if (Objects.equals(currentWorkshopDeptId, targetWorkshopDeptId)) {
            return;
        }

        List<SysDocNode> descendants = descendants(node);
        if (currentWorkshopDeptId != null && !descendants.isEmpty()) {
            throw new BusinessException("目录下存在内容，不能调整车间范围");
        }
        if (currentWorkshopDeptId == null && targetWorkshopDeptId != null) {
            Long assignedWorkshopDeptId = targetWorkshopDeptId;
            boolean conflict = descendants.stream()
                    .map(SysDocNode::getWorkshopDeptId)
                    .filter(Objects::nonNull)
                    .anyMatch(workshopDeptId -> !Objects.equals(workshopDeptId, assignedWorkshopDeptId));
            if (conflict) {
                throw new BusinessException("子目录已绑定其他车间，不能调整车间范围");
            }
            for (SysDocNode descendant : descendants) {
                if (descendant.getWorkshopDeptId() == null) {
                    descendant.setWorkshopDeptId(assignedWorkshopDeptId);
                    descendant.setUpdatedAt(LocalDateTime.now());
                    nodeMapper.updateById(descendant);
                }
            }
        }
        node.setWorkshopDeptId(targetWorkshopDeptId);
    }

    private List<SysDocNode> descendants(SysDocNode root) {
        List<SysDocNode> nodes = Objects.requireNonNullElse(nodeMapper.selectList(new LambdaQueryWrapper<SysDocNode>()
                .eq(SysDocNode::getSectionDeptId, root.getSectionDeptId())
                .eq(SysDocNode::getModuleType, normalizeModuleType(root.getModuleType()))
                .eq(SysDocNode::getDeleted, 0)), List.of());
        Map<Long, SysDocNode> nodeMap = nodes.stream()
                .filter(node -> node.getId() != null)
                .collect(Collectors.toMap(SysDocNode::getId, Function.identity(), (left, right) -> left));
        return nodes.stream()
                .filter(node -> !Objects.equals(node.getId(), root.getId()))
                .filter(node -> isDescendantOf(node, root.getId(), nodeMap))
                .toList();
    }

    private boolean isDescendantOf(SysDocNode node, Long rootId, Map<Long, SysDocNode> nodeMap) {
        Long parentId = node.getParentId();
        while (parentId != null) {
            if (Objects.equals(parentId, rootId)) {
                return true;
            }
            SysDocNode parent = nodeMap.get(parentId);
            if (parent == null) {
                return false;
            }
            parentId = parent.getParentId();
        }
        return false;
    }

    private void requireWorkshopDept(Long workshopDeptId) {
        if (workshopDeptId == null) {
            return;
        }
        SysDept workshop = deptMapper.selectById(workshopDeptId);
        if (workshop == null
                || !"WORKSHOP".equalsIgnoreCase(workshop.getDeptType())
                || !"ENABLED".equalsIgnoreCase(workshop.getStatus())
                || Integer.valueOf(1).equals(workshop.getDeleted())) {
            throw new BusinessException("请选择有效车间");
        }
        orgAssignmentService.lockDeptReference(workshopDeptId);
    }

    private int nextLevel(SysDocNode parent) {
        int level = parent.getLevel() == null ? 2 : parent.getLevel() + 1;
        if (level > 5) {
            throw new BusinessException("目录层级最多支持五层");
        }
        return level;
    }

    private boolean folderUploadAllowed(Long folderId, Long workshopDeptId) {
        List<Long> allowedIds = Objects.requireNonNullElse(nodeWorkshopScopeMapper.selectList(new LambdaQueryWrapper<SysDocNodeWorkshopScope>()
                        .eq(SysDocNodeWorkshopScope::getNodeId, folderId)), List.<SysDocNodeWorkshopScope>of())
                .stream()
                .map(SysDocNodeWorkshopScope::getWorkshopDeptId)
                .toList();
        return allowedIds.isEmpty() || allowedIds.contains(workshopDeptId);
    }

    private SysDocNode ensureWorkshopFolder(Long userId, SysDocNode parent, Long workshopDeptId) {
        SysDept workshop = submitterDept(workshopDeptId);
        return ensureWorkshopFolder(userId, parent, workshopDeptId, workshop == null ? "车间" : workshop.getDeptName());
    }

    private SysDocNode ensureWorkshopFolder(Long userId, SysDocNode parent, Long workshopDeptId, String workshopName) {
        List<SysDocNode> existing = Objects.requireNonNullElse(nodeMapper.selectList(new LambdaQueryWrapper<SysDocNode>()
                        .eq(SysDocNode::getParentId, parent.getId())
                        .eq(SysDocNode::getWorkshopDeptId, workshopDeptId)
                        .eq(SysDocNode::getDeleted, 0)
                        .orderByAsc(SysDocNode::getId)), List.of());
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }
        SysDocNode node = new SysDocNode();
        node.setSectionDeptId(parent.getSectionDeptId());
        node.setModuleType(MODULE_INTERNAL);
        node.setParentId(parent.getId());
        node.setNodeType("FOLDER");
        node.setNodeName(workshopName);
        node.setDocYear(parent.getDocYear());
        node.setSortOrder(0);
        node.setLevel(nextLevel(parent));
        node.setShowUploadProgress(0);
        node.setWorkshopUploadEnabled(0);
        node.setWorkshopDeptId(workshopDeptId);
        node.setCreatedBy(userId);
        node.setCreatedAt(LocalDateTime.now());
        node.setUpdatedAt(LocalDateTime.now());
        node.setDeleted(0);
        nodeMapper.insert(node);
        return node;
    }

    private void ensureConfiguredWorkshopFolders(Long userId, SysDocNode parent, List<Long> scopeIds) {
        for (SysDept workshop : scopedWorkshops(scopeIds)) {
            ensureWorkshopFolder(userId, parent, workshop.getId(), workshop.getDeptName());
        }
    }

    private List<SysDept> scopedWorkshops(List<Long> scopeIds) {
        Set<Long> allowedIds = new HashSet<>(normalizeVisibleWorkshopIds(scopeIds));
        return Objects.requireNonNullElse(deptMapper.selectList(new LambdaQueryWrapper<SysDept>()
                        .eq(SysDept::getDeleted, 0)
                        .eq(SysDept::getStatus, "ENABLED")), List.<SysDept>of())
                .stream()
                .filter(this::isWorkshop)
                .filter(dept -> allowedIds.isEmpty() || allowedIds.contains(dept.getId()))
                .sorted(Comparator.comparing(SysDept::getSortOrder, Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(SysDept::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    private void replaceNodeWorkshopScopes(Long nodeId, List<Long> workshopIds) {
        if (nodeId == null) {
            return;
        }
        nodeWorkshopScopeMapper.delete(new LambdaQueryWrapper<SysDocNodeWorkshopScope>()
                .eq(SysDocNodeWorkshopScope::getNodeId, nodeId));
        for (Long workshopId : normalizeVisibleWorkshopIds(workshopIds)) {
            requireWorkshopDept(workshopId);
            SysDocNodeWorkshopScope scope = new SysDocNodeWorkshopScope();
            scope.setNodeId(nodeId);
            scope.setWorkshopDeptId(workshopId);
            scope.setCreatedAt(LocalDateTime.now());
            nodeWorkshopScopeMapper.insert(scope);
        }
    }

    private void requireRootFolderManage(Long userId, Long userDeptId, boolean superAdmin, Long sectionDeptId, String moduleType) {
        requireSectionModule(sectionDeptId, moduleType);
        if (!canManageSection(userDeptId, superAdmin, sectionDeptId)) {
            throw new BusinessException(403, "只有科室用户或超级管理员可以维护资料");
        }
    }

    private boolean hasUndeletedDescendant(SysDocNode folder) {
        List<SysDocNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<SysDocNode>()
                .eq(SysDocNode::getSectionDeptId, folder.getSectionDeptId()));
        Map<Long, SysDocNode> nodeMap = nodes.stream()
                .collect(Collectors.toMap(SysDocNode::getId, Function.identity(), (a, b) -> a));
        for (SysDocNode node : nodes) {
            if (Objects.equals(node.getId(), folder.getId()) || node.getDeleted() != null && node.getDeleted() == 1) {
                continue;
            }
            Long parentId = node.getParentId();
            while (parentId != null) {
                if (Objects.equals(parentId, folder.getId())) {
                    return true;
                }
                SysDocNode parent = nodeMap.get(parentId);
                if (parent == null) {
                    break;
                }
                parentId = parent.getParentId();
            }
        }
        return false;
    }

    private Long itemSectionDeptId(SysDocItem item) {
        if (item.getSectionDeptId() != null) {
            return item.getSectionDeptId();
        }
        return requireCategory(item.getCategoryId()).getSectionDeptId();
    }

    private Long itemSectionDeptId(SysDocItem item, SysDocCategory category) {
        if (item.getSectionDeptId() != null) {
            return item.getSectionDeptId();
        }
        if (category != null) {
            return category.getSectionDeptId();
        }
        throw new BusinessException("资料入口所属科室不存在");
    }

    private SysDept requireSection(Long sectionDeptId) {
        SysDept dept = deptMapper.selectById(sectionDeptId);
        if (dept == null || dept.getDeleted() != null && dept.getDeleted() == 1 || !isSection(dept)) {
            throw new BusinessException("科室不存在");
        }
        return dept;
    }

    private SysDept requireSectionModule(Long sectionDeptId, String moduleType) {
        SysDept dept = requireSection(sectionDeptId);
        if (FixedDocNavigation.isDocSection(dept) && !MODULE_RULES.equals(moduleType)) {
            throw new BusinessException("规章专用入口仅支持规章制度资料");
        }
        return dept;
    }

    private SysDept submitterDept(Long userDeptId) {
        if (userDeptId == null) {
            return null;
        }
        SysDept dept = deptMapper.selectById(userDeptId);
        if (dept == null || dept.getDeleted() != null && dept.getDeleted() == 1) {
            return null;
        }
        return dept;
    }

    private SysDocCategory requireCategory(Long id) {
        if (id == null) {
            throw new BusinessException("二级菜单不存在");
        }
        SysDocCategory category = categoryMapper.selectById(id);
        if (category == null || category.getDeleted() != null && category.getDeleted() == 1) {
            throw new BusinessException("二级菜单不存在");
        }
        return category;
    }

    private SysDocNode requireNode(Long id) {
        SysDocNode node = nodeMapper.selectById(id);
        if (node == null || node.getDeleted() != null && node.getDeleted() == 1) {
            throw new BusinessException("目录节点不存在");
        }
        return node;
    }

    private record NodePlacement(Long sectionDeptId, Long parentId, int level, String moduleType, Long workshopDeptId) {
    }

    private record WorkshopScopeResolution(boolean valid, Long workshopDeptId) {
        private static WorkshopScopeResolution shared() {
            return new WorkshopScopeResolution(true, null);
        }

        private WorkshopScopeResolution with(Long ownWorkshopDeptId) {
            if (!valid || ownWorkshopDeptId == null) {
                return this;
            }
            if (workshopDeptId != null && !Objects.equals(workshopDeptId, ownWorkshopDeptId)) {
                return new WorkshopScopeResolution(false, null);
            }
            return new WorkshopScopeResolution(true, ownWorkshopDeptId);
        }

        private boolean visibleTo(Long userDeptId) {
            return valid && (workshopDeptId == null || Objects.equals(workshopDeptId, userDeptId));
        }

        private boolean editableBy(Long userDeptId) {
            return valid && workshopDeptId != null && Objects.equals(workshopDeptId, userDeptId);
        }
    }

    private SysDocItem requireItem(Long id) {
        SysDocItem item = itemMapper.selectById(id);
        if (item == null || item.getDeleted() != null && item.getDeleted() == 1) {
            throw new BusinessException("资料入口不存在");
        }
        return item;
    }

    private SysRepairProjectTemplate requireRepairTemplate(Long id) {
        SysRepairProjectTemplate template = repairTemplateMapper.selectById(id);
        if (template == null || template.getDeleted() != null && template.getDeleted() == 1) {
            throw new BusinessException("大修项目模板不存在");
        }
        return template;
    }

    private Long resolveRepairTemplateLibraryId(Long userId, Long userDeptId, SysRepairProjectTemplateItem request) {
        if (request.getId() != null) {
            SysRepairProjectTemplateItem item = requireRepairTemplateItem(request.getId());
            if (item.getTemplateId() != null) {
                return item.getTemplateId();
            }
        }
        List<SysRepairProjectTemplate> templates = repairTemplateMapper.selectList(new LambdaQueryWrapper<SysRepairProjectTemplate>()
                .eq(SysRepairProjectTemplate::getTemplateName, DEFAULT_REPAIR_TEMPLATE_LIBRARY_NAME)
                .eq(SysRepairProjectTemplate::getDeleted, 0)
                .orderByAsc(SysRepairProjectTemplate::getId));
        if (!templates.isEmpty()) {
            return templates.getFirst().getId();
        }
        orgAssignmentService.lockDeptReference(userDeptId);
        SysRepairProjectTemplate template = new SysRepairProjectTemplate();
        template.setTemplateName(DEFAULT_REPAIR_TEMPLATE_LIBRARY_NAME);
        template.setSectionDeptId(userDeptId);
        template.setSortOrder(0);
        template.setCreatedBy(userId);
        template.setCreatedAt(LocalDateTime.now());
        template.setUpdatedAt(LocalDateTime.now());
        template.setDeleted(0);
        repairTemplateMapper.insert(template);
        return template.getId();
    }

    private SysRepairProjectTemplateItem requireRepairTemplateItem(Long id) {
        SysRepairProjectTemplateItem item = repairTemplateItemMapper.selectById(id);
        if (item == null || item.getDeleted() != null && item.getDeleted() == 1) {
            throw new BusinessException("模板资料项不存在");
        }
        return item;
    }

    private void requireRepairTemplateManage(Long userId, Long userDeptId, boolean superAdmin) {
        if (superAdmin) {
            return;
        }
        SysDept dept = userDeptId == null ? null : deptMapper.selectById(userDeptId);
        Set<Long> adminUserIds = orgAssignmentService.adminUserIds();
        boolean techSectionAdmin = dept != null
                && "技术科".equals(dept.getDeptName())
                && adminUserIds != null
                && adminUserIds.contains(userId);
        if (!techSectionAdmin) {
            throw new BusinessException(403, "只有技术科管理员可以维护房建大修项目模板");
        }
    }

    private boolean isUnderRepairFolder(SysDocNode node) {
        SysDocNode current = node;
        while (current != null) {
            if ("房建大修".equals(current.getNodeName())) {
                return true;
            }
            if (current.getParentId() == null) {
                return false;
            }
            current = nodeMapper.selectById(current.getParentId());
        }
        return false;
    }

    private boolean isRepairChildFolder(SysDocNode node) {
        if ("房建大修".equals(node.getNodeName())) {
            return false;
        }
        SysDocNode current = node;
        while (current != null && current.getParentId() != null) {
            current = nodeMapper.selectById(current.getParentId());
            if (current != null && "房建大修".equals(current.getNodeName())) {
                return true;
            }
        }
        return false;
    }

    private List<SysDept> sectionDepts(String moduleType) {
        List<SysDept> depts = deptMapper.selectList(new LambdaQueryWrapper<SysDept>()
                        .eq(SysDept::getDeleted, 0)
                        .eq(SysDept::getStatus, "ENABLED"));
        return FixedDocNavigation.ordered(Objects.requireNonNullElse(depts, List.of()), normalizeModuleType(moduleType));
    }

    private boolean isSection(Long deptId) {
        SysDept dept = deptId == null ? null : deptMapper.selectById(deptId);
        return dept != null && isSection(dept);
    }

    private boolean isSectionUser(Long deptId) {
        SysDept dept = deptId == null ? null : deptMapper.selectById(deptId);
        return dept != null
                && "SECTION".equalsIgnoreCase(dept.getDeptType())
                && "ENABLED".equalsIgnoreCase(dept.getStatus())
                && !Integer.valueOf(1).equals(dept.getDeleted());
    }

    private boolean isWorkshop(Long deptId) {
        SysDept dept = deptId == null ? null : deptMapper.selectById(deptId);
        return dept != null && isWorkshop(dept);
    }

    private boolean isSection(SysDept dept) {
        if ("SECTION".equalsIgnoreCase(dept.getDeptType()) || FixedDocNavigation.isDocSection(dept)) {
            return true;
        }
        return dept.getParentId() != null && dept.getParentId() > 0 && !"机关".equals(dept.getDeptName());
    }

    private boolean isWorkshop(SysDept dept) {
        if ("WORKSHOP".equalsIgnoreCase(dept.getDeptType())) {
            return true;
        }
        return dept.getDeptName() != null && dept.getDeptName().contains("车间");
    }

    private String requiredText(String value, String message) {
        if (value == null || value.trim().isBlank()) {
            throw new BusinessException(message);
        }
        return value.trim();
    }

    private String optionalText(String value) {
        if (value == null || value.trim().isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String normalizeFileType(String fileType) {
        if (fileType == null || fileType.trim().isBlank()) {
            return "OTHER";
        }
        String normalized = fileType.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "WORD", "EXCEL", "PPT", "PDF", "IMAGE", "ZIP", "OTHER" -> normalized;
            default -> "OTHER";
        };
    }

    private String inferFileTypeFromFilename(String filename) {
        String extension = extension(filename);
        return switch (extension) {
            case "doc", "docx" -> "WORD";
            case "xls", "xlsx" -> "EXCEL";
            case "ppt", "pptx" -> "PPT";
            case "pdf" -> "PDF";
            case "zip" -> "ZIP";
            case "png", "jpg", "jpeg", "gif", "bmp", "webp" -> "IMAGE";
            default -> "OTHER";
        };
    }

    private void validateAllowedUploadExtension(String extension) {
        if (extension == null || extension.isBlank() || !ALLOWED_UPLOAD_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT))) {
            throw new BusinessException("不支持上传该类型文件");
        }
    }

    private Integer resolveFolderDocYear(Long parentId, Integer docYear) {
        if (parentId == null) {
            return requiredDocYear(docYear, "请选择资料年份");
        }
        SysDocNode parent = requireNode(parentId);
        return parent.getDocYear() == null ? requiredDocYear(docYear, "请选择资料年份") : parent.getDocYear();
    }

    private Integer resolveFileDocYear(Long parentId, Integer docYear) {
        if (docYear != null) {
            return requiredDocYear(docYear, "请选择文件年份");
        }
        SysDocNode parent = requireNode(parentId);
        return requiredDocYear(parent.getDocYear(), "请选择文件年份");
    }

    private Integer requiredDocYear(Integer docYear, String emptyMessage) {
        if (docYear == null) {
            throw new BusinessException(emptyMessage);
        }
        if (docYear < 1000 || docYear > 9999) {
            throw new BusinessException("文件年份必须为四位年份");
        }
        return docYear;
    }

    private String normalizeBusinessType(SysDocItem item) {
        if (item.getBusinessType() == null || item.getBusinessType().trim().isBlank()) {
            return item.getAttachmentEnabled() != null && item.getAttachmentEnabled() == 1 ? "UPLOAD" : "ISSUED";
        }
        return normalizeBusinessType(item.getBusinessType());
    }

    private String normalizeModuleType(String moduleType) {
        if (moduleType == null || moduleType.trim().isBlank()) {
            return MODULE_INTERNAL;
        }
        String normalized = moduleType.trim().toUpperCase(Locale.ROOT);
        return MODULE_RULES.equals(normalized) ? MODULE_RULES : MODULE_INTERNAL;
    }

    private String normalizeBusinessType(String businessType) {
        if (businessType == null || businessType.trim().isBlank()) {
            return "ISSUED";
        }
        String normalized = businessType.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "UPLOAD", "ISSUED" -> normalized;
            default -> "ISSUED";
        };
    }

    private String normalizeBusinessTypeOrNull(String businessType) {
        if (businessType == null || businessType.trim().isBlank()) {
            return null;
        }
        String normalized = businessType.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "UPLOAD", "ISSUED" -> normalized;
            default -> null;
        };
    }

    private String normalizeSubmitterMode(String submitterMode) {
        if (submitterMode == null || submitterMode.trim().isBlank()) {
            return "SINGLE";
        }
        String normalized = submitterMode.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "SINGLE", "MULTIPLE" -> normalized;
            default -> "SINGLE";
        };
    }

    private boolean isUploadItem(SysDocItem item) {
        return "UPLOAD".equals(normalizeBusinessType(item));
    }

    private Integer booleanFlag(Boolean value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        return Boolean.TRUE.equals(value) ? 1 : 0;
    }

    private String extension(String filename) {
        int idx = filename.lastIndexOf('.');
        return idx >= 0 && idx < filename.length() - 1 ? filename.substring(idx + 1).toLowerCase(Locale.ROOT) : "";
    }

    private String name(SysDept dept) {
        return dept == null ? null : dept.getDeptName();
    }

    private String displayName(SysUser user) {
        if (user.getRealName() != null && !user.getRealName().isBlank()) {
            return user.getRealName();
        }
        if (user.getPhone() != null && !user.getPhone().isBlank()) {
            return user.getPhone();
        }
        return user.getUsername();
    }

    private static class StoredMultipartFile implements MultipartFile {
        private final String name;
        private final String originalFilename;
        private final String contentType;
        private final byte[] bytes;

        private StoredMultipartFile(String name, String originalFilename, String contentType, byte[] bytes) {
            this.name = name;
            this.originalFilename = originalFilename;
            this.contentType = contentType;
            this.bytes = bytes == null ? new byte[0] : bytes;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(java.io.File dest) throws IOException {
            java.nio.file.Files.write(dest.toPath(), bytes);
        }
    }
}
