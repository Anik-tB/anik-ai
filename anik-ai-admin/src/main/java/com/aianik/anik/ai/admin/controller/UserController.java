package com.aianik.anik.ai.admin.controller;

import com.aianik.anik.ai.admin.service.LoginTokens;
import org.springframework.http.ResponseCookie;
import org.springframework.http.HttpHeaders;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import com.aianik.anik.ai.common.model.Result;
import com.aianik.anik.ai.admin.security.annotation.LoginRequired;
import com.aianik.anik.ai.admin.vo.PageResult;
import com.aianik.anik.ai.admin.enums.RoleEnum;
import com.aianik.anik.ai.admin.vo.ChangePasswordRequestVO;
import com.aianik.anik.ai.admin.vo.LoginRequestVO;
import com.aianik.anik.ai.admin.vo.LoginResponseVO;
import com.aianik.anik.ai.admin.vo.ResetPasswordRequestVO;
import com.aianik.anik.ai.admin.vo.UserCreateRequestVO;
import com.aianik.anik.ai.admin.vo.UserInfoVO;
import com.aianik.anik.ai.admin.vo.UserQueryVO;
import com.aianik.anik.ai.admin.vo.UserUpdateRequestVO;
import com.aianik.anik.ai.admin.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * usercontroller
 *
 * @author opensnail
 * @date 2025-07-12
 */
@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    /**
     * user login (account password)
     */
    @PostMapping("/login")
    public LoginResponseVO login(@RequestBody @Valid LoginRequestVO requestVO,
                                 HttpServletRequest request, HttpServletResponse response) {
        LoginResponseVO login = userService.login(requestVO, request.getRemoteAddr());
        // Pictures are loaded by the browser itself, without the login header. This cookie is only read there.
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(ResourceController.COOKIE, login.getToken())
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Strict")
                .path(request.getContextPath() + "/resource")
                .maxAge(LoginTokens.VALID_FOR)
                .build().toString());
        return login;
    }

    /**
     * user registration
     */
    @PostMapping("/register")
    public Result<String> register(@RequestBody @Valid LoginRequestVO requestVO) {
        userService.register(requestVO);
        return Result.ok("Registration successful", "Registration successful");
    }

    /**
     * Get user information
     */
    @GetMapping
    @LoginRequired(role = RoleEnum.USER)
    public UserInfoVO getUserInfo() {
       return userService.getUserInfo();
    }

    /**
     * Create user (administrator)
     */
    @PostMapping
    @LoginRequired(role = RoleEnum.ADMIN)
    public Result<String> createUser(@RequestBody @Valid UserCreateRequestVO requestVO) {
        userService.createUser(requestVO);
        return Result.ok("Created successfully", "Created successfully");
    }

    /**
     * Get user list (administrator)
     */
    @GetMapping("/page/list")
    @LoginRequired(role = RoleEnum.ADMIN)
    public PageResult<List<UserInfoVO>> getPageUserList(UserQueryVO queryVO) {
       return userService.getPageUserList(queryVO);
    }

    /**
     * Authorized user (administrator)
     */

    /**
     * renewUser info (administrator) - unified renew interface
     */
    @PutMapping("/{id}")
    @LoginRequired(role = RoleEnum.ADMIN)
    public Result<String> updateUser(@PathVariable("id") Long id, @RequestBody @Valid UserUpdateRequestVO requestVO) {
        userService.updateUser(id, requestVO);
        return Result.ok("Update successful", "Update successful");
    }

    /**
     * renewuser role (administrator)
     */
    @PutMapping("/{id}/role")
    @LoginRequired(role = RoleEnum.ADMIN)
    public Result<String> updateUserRole(@PathVariable("id") Long id, @RequestParam Integer role) {
        userService.updateUserRole(id, role);
        return Result.ok("Update successful", "Update successful");
    }

    /**
     * User can change password by himself (need to verify old password)
     */
    @PutMapping("/password")
    @LoginRequired(role = RoleEnum.USER)
    public Result<String> changePassword(@RequestBody @Valid ChangePasswordRequestVO requestVO) {
        userService.changePassword(requestVO);
        return Result.ok("Modification successful", "Password changed successfully, please log in again");
    }

    /**
     * Reset user password (administrator)
     */
    @PutMapping("/{id}/password")
    @LoginRequired(role = RoleEnum.ADMIN)
    public Result<String> resetUserPassword(@PathVariable("id") Long id, @RequestBody ResetPasswordRequestVO requestVO) {
        userService.resetUserPassword(id, requestVO.getPassword());
        return Result.ok("Reset successful", "Reset successful");
    }

    /**
     * deleteuser（administrator）
     */
    @DeleteMapping("/{id}")
    @LoginRequired(role = RoleEnum.ADMIN)
    public Result<String> deleteUser(@PathVariable("id") Long id) {
        userService.deleteUser(id);
        return Result.ok("Delete successfully", "Delete successfully");
    }
}
