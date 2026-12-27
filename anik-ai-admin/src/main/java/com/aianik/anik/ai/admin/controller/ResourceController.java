package com.aianik.anik.ai.admin.controller;

import java.util.Set;
import org.springframework.web.util.WebUtils;
import org.springframework.http.ContentDisposition;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Cookie;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.persistence.agent.po.AgentPO;
import com.aianik.anik.ai.persistence.agent.mapper.AgentMapper;
import com.aianik.anik.ai.common.execption.AnikAiAuthenticationException;
import com.aianik.anik.ai.admin.enums.RoleEnum;
import com.aianik.anik.ai.admin.interceptor.AuthenticationInterceptor;
import com.aianik.anik.ai.admin.service.LoginTokens;
import com.aianik.anik.ai.admin.security.annotation.LoginRequired;
import com.aianik.anik.ai.admin.security.annotation.OriginalControllerReturnValue;
import com.aianik.anik.ai.admin.service.resource.ResourceAdminService;
import com.aianik.anik.ai.admin.vo.PageResult;
import com.aianik.anik.ai.admin.vo.resource.ResourceQueryVO;
import com.aianik.anik.ai.admin.vo.resource.ResourceResponseVO;
import com.aianik.anik.ai.admin.vo.resource.ResourceUploadRequestVO;
import com.aianik.anik.ai.common.model.Result;
import com.aianik.anik.ai.features.resource.ResourceService;
import com.aianik.anik.ai.persistence.resource.po.ResourcePO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/resource")
@RequiredArgsConstructor
public class ResourceController {

    public static final String COOKIE = "anik_ai_file";

    private static final Set<String> PICTURES = Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp", "image/bmp", "image/x-icon", "image/svg+xml");


    private final ResourceAdminService resourceAdminService;
    private final ResourceService resourceService;
    private final LoginTokens loginTokens;
    private final AgentMapper agentMapper;

    @PostMapping("/upload")
    @LoginRequired
    public Result<ResourceResponseVO> upload(@RequestParam("file") MultipartFile file,
                                              ResourceUploadRequestVO request) {
        return Result.ok(resourceAdminService.upload(file, request));
    }

    @GetMapping("/{id}/preview")
    @OriginalControllerReturnValue
    public ResponseEntity<InputStreamResource> preview(@PathVariable("id") Long id, HttpServletRequest request) {
        ResourcePO resource = readable(id, request);
        return resource == null ? ResponseEntity.notFound().build() : file(resource, inlineType(resource));
    }

    @GetMapping("/{id}/download")
    @OriginalControllerReturnValue
    public ResponseEntity<InputStreamResource> download(@PathVariable("id") Long id, HttpServletRequest request) {
        ResourcePO resource = readable(id, request);
        return resource == null ? ResponseEntity.notFound().build() : file(resource, null);
    }

    @DeleteMapping("/{id}")
    @LoginRequired
    public Result<Void> delete(@PathVariable("id") Long id) {
        resourceAdminService.delete(id);
        return Result.ok(null);
    }

    @GetMapping("/page")
    @LoginRequired
    public PageResult<List<ResourceResponseVO>> page(ResourceQueryVO query) {
        return resourceAdminService.page(query);
    }

    /**
     * Pictures of agents are public. Everything else needs a login: administrators may open all files,
     * other users pictures and their own files. Without permission the answer is "not found".
     */
    private ResourcePO readable(Long id, HttpServletRequest request) {
        ResourcePO resource = resourceService.getById(id);
        if (resource == null) {
            return null;
        }
        boolean picture = PICTURES.contains(resource.getMimeType());
        if (picture && resource.getAccessUrl() != null && agentMapper.selectCount(
                new LambdaQueryWrapper<AgentPO>().eq(AgentPO::getAvatar, resource.getAccessUrl())) > 0) {
            return resource;
        }
        UserPO user = visitor(request);
        if (user == null) {
            return null;
        }
        boolean allowed = RoleEnum.isAdmin(user.getRole()) || picture || user.getId().equals(resource.getCreatorId());
        return allowed ? resource : null;
    }

    private UserPO visitor(HttpServletRequest request) {
        String token = request.getHeader(AuthenticationInterceptor.AUTHENTICATION);
        Cookie cookie = WebUtils.getCookie(request, COOKIE);
        if ((token == null || token.isBlank()) && cookie != null) {
            token = cookie.getValue();
        }
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            return loginTokens.verify(token);
        } catch (AnikAiAuthenticationException e) {
            return null;
        }
    }

    /** The type to show a file with, or null if it can only be downloaded. Web pages are shown as text. */
    private static MediaType inlineType(ResourcePO resource) {
        String type = resource.getMimeType() == null ? "" : resource.getMimeType();
        if (PICTURES.contains(type) || "application/pdf".equals(type)) {
            return MediaType.parseMediaType(type);
        }
        if (type.startsWith("text/") || "application/json".equals(type)) {
            return new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);
        }
        return null;
    }

    private ResponseEntity<InputStreamResource> file(ResourcePO resource, MediaType inline) {
        ResponseEntity.BodyBuilder answer = ResponseEntity.ok()
                .contentType(inline != null ? inline : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.builder(inline != null ? "inline" : "attachment")
                        .filename(resource.getOriginalName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300");
        if (!MediaType.APPLICATION_PDF.equals(inline)) {
            answer.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox");
        }
        return answer.body(new InputStreamResource(resourceService.load(resource.getId())));
    }
}
