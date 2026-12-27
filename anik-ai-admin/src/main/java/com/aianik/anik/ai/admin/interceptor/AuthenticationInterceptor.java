package com.aianik.anik.ai.admin.interceptor;

import com.aianik.anik.ai.admin.service.LoginTokens;
import cn.hutool.core.util.StrUtil;
import com.aianik.anik.ai.common.execption.AnikAiAuthenticationException;
import com.aianik.anik.ai.admin.security.annotation.LoginRequired;
import com.aianik.anik.ai.admin.enums.RoleEnum;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.persistence.security.UserSessionUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;

/**
 * system login authentication interceptor
 *
 * @author: byteblogs
 * @date:2023-04-26 12:52
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class AuthenticationInterceptor implements HandlerInterceptor {
    public static final String AUTHENTICATION = "Anik-Ai-Auth";
    private final LoginTokens loginTokens;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // If it is not mapped to a method, pass it directly
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        Method method = handlerMethod.getMethod();
        //Check if there is LoginRequired annotation, if not, skip authentication
        if (!method.isAnnotationPresent(LoginRequired.class)) {
            return true;
        }

        LoginRequired loginRequired = method.getAnnotation(LoginRequired.class);
        if (!loginRequired.required()) {
            return true;
        }

        // Get the token from the request header
        String token = request.getHeader(AUTHENTICATION);
        if (StrUtil.isBlank(token)) {
            throw new AnikAiAuthenticationException("Not logged in or your login has expired");
        }

        //Verify token and get user information
        UserPO userPO = loginTokens.verify(token);

        // Check role permissions
        RoleEnum requiredRole = loginRequired.role();
        if (requiredRole == RoleEnum.ADMIN && !RoleEnum.isAdmin(userPO.getRole())) {
            throw new AnikAiAuthenticationException("Insufficient permissions");
        }

        //Store User info to ThreadLocal
        UserSessionUtils.setUserSession(userPO);
        
        return true;
    }

    /**
     * Verify token and get user information
     */

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) throws Exception {
        // You can do some post-processing here
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        // Clean up ThreadLocal to prevent memory leaks
        UserSessionUtils.clearUserSession();
    }
}
