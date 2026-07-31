package cn.datong.standard.controller;

import cn.datong.standard.common.ApiResponse;
import cn.datong.standard.dto.CurrentUser;
import cn.datong.standard.dto.DocAttachmentPreview;
import cn.datong.standard.entity.SysDocItemAttachment;
import cn.datong.standard.service.DocWorkspaceService;
import cn.datong.standard.storage.FileStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocItemAttachmentControllerTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void previewItemAttachmentSupportsImageInlinePreview() {
        DocWorkspaceService docWorkspaceService = mock(DocWorkspaceService.class);
        DocItemAttachmentController controller = new DocItemAttachmentController(docWorkspaceService, mock(FileStorageService.class));
        CurrentUser currentUser = new CurrentUser(1L, 2L, true);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
        SysDocItemAttachment attachment = new SysDocItemAttachment();
        attachment.setId(7L);
        attachment.setOriginalFileName("现场照片.png");
        attachment.setExtension("png");
        attachment.setMimeType("image/png");
        when(docWorkspaceService.requireItemAttachment(1L, 2L, true, 7L)).thenReturn(attachment);

        ApiResponse<DocAttachmentPreview> response = controller.previewItemAttachment(7L);

        assertThat(response.getData().previewType()).isEqualTo("IMAGE");
        assertThat(response.getData().fileType()).isEqualTo("PNG");
        assertThat(response.getData().url()).isEqualTo("/api/doc-item-attachments/7/inline");
    }

    @Test
    void previewItemAttachmentReturnsOnlyOfficeConfigWhenOfficePreviewEnabled() {
        DocWorkspaceService docWorkspaceService = mock(DocWorkspaceService.class);
        DocItemAttachmentController controller = new DocItemAttachmentController(docWorkspaceService, mock(FileStorageService.class));
        ReflectionTestUtils.setField(controller, "onlyOfficeEnabled", true);
        ReflectionTestUtils.setField(controller, "onlyOfficeUrl", "http://localhost:8082");
        CurrentUser currentUser = new CurrentUser(1L, 2L, true);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
        SysDocItemAttachment attachment = new SysDocItemAttachment();
        attachment.setId(8L);
        attachment.setOriginalFileName("统计表.xlsx");
        attachment.setExtension("xlsx");
        attachment.setMimeType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        when(docWorkspaceService.requireItemAttachment(1L, 2L, true, 8L)).thenReturn(attachment);

        ApiResponse<DocAttachmentPreview> response = controller.previewItemAttachment(8L);

        assertThat(response.getData().previewType()).isEqualTo("ONLYOFFICE");
        assertThat(response.getData().fileType()).isEqualTo("XLSX");
        assertThat(response.getData().url()).startsWith("/api/doc-item-attachments/8/ticket-download?ticket=");
        assertThat(response.getData().url()).doesNotContain("access_token");
        assertThat(response.getData().documentServerUrl()).isEqualTo("http://localhost:8082");
    }

    @Test
    void previewItemAttachmentDoesNotInlineSvgImages() {
        DocWorkspaceService docWorkspaceService = mock(DocWorkspaceService.class);
        DocItemAttachmentController controller = new DocItemAttachmentController(docWorkspaceService, mock(FileStorageService.class));
        CurrentUser currentUser = new CurrentUser(1L, 2L, true);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
        SysDocItemAttachment attachment = new SysDocItemAttachment();
        attachment.setId(9L);
        attachment.setOriginalFileName("图标.svg");
        attachment.setExtension("svg");
        attachment.setMimeType("image/svg+xml");
        when(docWorkspaceService.requireItemAttachment(1L, 2L, true, 9L)).thenReturn(attachment);

        ApiResponse<DocAttachmentPreview> response = controller.previewItemAttachment(9L);

        assertThat(response.getData().previewType()).isEqualTo("UNSUPPORTED");
        assertThat(response.getData().url()).isNull();
    }

    @Test
    void publicControllersExposeOnlyOrdinaryFileAttachmentRoutes() {
        List<String> routes = Stream.of(DocItemController.class, DocCategoryController.class, DocItemAttachmentController.class)
                .flatMap(type -> Arrays.stream(type.getDeclaredMethods()).map(method -> {
                    RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
                    RequestMapping methodMapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                    if (methodMapping == null || methodMapping.path().length == 0 && methodMapping.value().length == 0) {
                        return "";
                    }
                    String base = classMapping == null ? "" : firstPath(classMapping);
                    return base + firstPath(methodMapping);
                }))
                .filter(route -> !route.isBlank())
                .toList();

        assertThat(routes).noneMatch(route -> route.contains("submissions")
                || route.contains("my-submission")
                || route.contains("doc-attachments"));
        assertThat(routes).contains(
                "/api/doc-item-attachments/{id}/download",
                "/api/doc-item-attachments/{id}/preview",
                "/api/doc-item-attachments/{id}/inline",
                "/api/doc-item-attachments/{id}/ticket-download",
                "/api/doc-item-attachments/{id}"
        );
    }

    private String firstPath(RequestMapping mapping) {
        if (mapping.path().length > 0) {
            return mapping.path()[0];
        }
        return mapping.value().length > 0 ? mapping.value()[0] : "";
    }
}
