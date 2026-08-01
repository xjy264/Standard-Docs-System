package cn.datong.standard.dto;

import java.time.LocalDateTime;
import java.util.List;

public record DocNodeRequest(
        Long sectionDeptId,
        Long parentId,
        String nodeName,
        Integer sortOrder,
        Long targetParentId,
        Boolean attachmentEnabled,
        String contentHtml,
        String fileType,
        Integer docYear,
        Long workshopDeptId,
        Boolean showUploadProgress,
        String moduleType,
        Integer progressTarget
) {
    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, null, null, null, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, null, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          String businessType,
                          String submitterMode,
                          List<DocUploadRequirementRequest> requirements) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, null, null, null, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear,
                          String businessType,
                          String submitterMode,
                          List<DocUploadRequirementRequest> requirements) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, null, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear,
                          String businessType,
                          String submitterMode,
                          Boolean showUploadProgress) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, showUploadProgress, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear,
                          String businessType,
                          String submitterMode,
                          List<DocUploadRequirementRequest> requirements,
                          LocalDateTime uploadDeadline,
                          Boolean workshopUploadEnabled,
                          List<Long> visibleWorkshopIds) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, null, null, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear,
                          String businessType,
                          String submitterMode,
                          List<DocUploadRequirementRequest> requirements,
                          LocalDateTime uploadDeadline,
                          Boolean workshopUploadEnabled,
                          List<Long> visibleWorkshopIds,
                          Boolean showUploadProgress,
                          String moduleType) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, showUploadProgress, moduleType, null);
    }

    public DocNodeRequest(Long sectionDeptId,
                          Long parentId,
                          String nodeName,
                          Integer sortOrder,
                          Long targetParentId,
                          Boolean attachmentEnabled,
                          String contentHtml,
                          String fileType,
                          Integer docYear,
                          String businessType,
                          String submitterMode,
                          List<DocUploadRequirementRequest> requirements,
                          LocalDateTime uploadDeadline,
                          Boolean workshopUploadEnabled,
                          List<Long> visibleWorkshopIds,
                          Boolean showUploadProgress,
                          String moduleType,
                          Integer progressTarget) {
        this(sectionDeptId, parentId, nodeName, sortOrder, targetParentId, attachmentEnabled,
                contentHtml, fileType, docYear, null, showUploadProgress, moduleType, progressTarget);
    }
}
