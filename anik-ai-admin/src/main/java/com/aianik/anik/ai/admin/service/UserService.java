package com.aianik.anik.ai.admin.service;

import com.aianik.anik.ai.persistence.security.PasswordHasher;
import org.springframework.beans.factory.annotation.Value;
import cn.hutool.core.util.StrUtil;
import com.aianik.anik.ai.persistence.admin.mapper.UserMapper;
import com.aianik.anik.ai.admin.vo.PageResult;
import com.aianik.anik.ai.admin.enums.RoleEnum;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.admin.vo.ChangePasswordRequestVO;
import com.aianik.anik.ai.admin.vo.LoginRequestVO;
import com.aianik.anik.ai.admin.vo.LoginResponseVO;
import com.aianik.anik.ai.admin.vo.UserCreateRequestVO;
import com.aianik.anik.ai.admin.vo.UserInfoVO;
import com.aianik.anik.ai.admin.vo.UserQueryVO;
import com.aianik.anik.ai.admin.vo.UserUpdateRequestVO;
import com.aianik.anik.ai.persistence.security.UserSessionUtils;
import com.aianik.anik.ai.common.execption.AnikAiCommonException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.PageDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * User service
 *
 * @author opensnail
 * @date 2025-07-12
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {
    private static final int MIN_PASSWORD = 8;

    private final UserMapper userMapper;
    private final LoginTokens loginTokens;
    private final LoginLimiter loginLimiter;

    @Value("${anik-ai.security.allow-registration:false}")
    private boolean allowRegistration;
    

    /**
     * Create user (administrator)
     */
    public void createUser(UserCreateRequestVO requestVO) {
        if (StrUtil.isBlank(requestVO.getUsername())) {
            throw new AnikAiCommonException("Username cannot be empty");
        }
        
        if (StrUtil.isBlank(requestVO.getPassword())) {
            throw new AnikAiCommonException("Password cannot be empty");
        }

        if (requestVO.getPassword().length() < MIN_PASSWORD) {
            throw new AnikAiCommonException("The password length cannot be less than " + MIN_PASSWORD + " characters");
        }

        if (requestVO.getRole() == null) {
            throw new AnikAiCommonException("Role cannot be empty");
        }

        if (!RoleEnum.getEnumTypeMap().containsKey(requestVO.getRole())) {
            throw new AnikAiCommonException("Invalid role");
        }

        // Check if username already exists
        UserPO existUser = userMapper.selectOne(
            new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, requestVO.getUsername())
        );
        
        if (existUser != null) {
            throw new AnikAiCommonException("Username already exists");
        }

        // If an email is provided, check whether the email already exists
        if (StrUtil.isNotBlank(requestVO.getEmail())) {
            UserPO existEmailUser = userMapper.selectOne(
                new LambdaQueryWrapper<UserPO>().eq(UserPO::getEmail, requestVO.getEmail())
            );
            
            if (existEmailUser != null) {
                throw new AnikAiCommonException("Email already exists");
            }
        }

        //Create new user
        UserPO userPO = new UserPO();
        userPO.setRole(requestVO.getRole());
        userPO.setUsername(requestVO.getUsername());
        //If an email address is provided, use the email address, otherwise use the username.
        if (StrUtil.isNotBlank(requestVO.getEmail())) {
            userPO.setEmail(requestVO.getEmail());
        }
        userPO.setPassword(PasswordHasher.hash(requestVO.getPassword()));
        userMapper.insert(userPO);
        
        log.info("The administrator successfully created a new user: username={}, role={}", requestVO.getUsername(), requestVO.getRole());
    }

    /**
     * user registration
     */
    public void register(LoginRequestVO requestVO) {
        if (!allowRegistration) {
            throw new AnikAiCommonException("Registration is switched off. Please ask an administrator for an account.");
        }
        if (StrUtil.isBlank(requestVO.getUsername())) {
            throw new AnikAiCommonException("Account cannot be empty");
        }
        
        if (StrUtil.isBlank(requestVO.getPassword())) {
            throw new AnikAiCommonException("Password cannot be empty");
        }

        if (requestVO.getPassword().length() < MIN_PASSWORD) {
            throw new AnikAiCommonException("The password length cannot be less than " + MIN_PASSWORD + " characters");
        }

        //Check if username already exists (email/login name, any duplicate will not register)
        UserPO existUser = userMapper.selectOne(
            new LambdaQueryWrapper<UserPO>()
                .eq(UserPO::getEmail, requestVO.getUsername())
                .or()
                .eq(UserPO::getUsername, requestVO.getUsername())
        );
        
        if (existUser != null) {
            throw new AnikAiCommonException("Account already exists");
        }

        //Create a new user (the login account also writes username and email, consistent with the login query)
        UserPO userPO = new UserPO();
        userPO.setRole(RoleEnum.USER.getRoleId());
        userPO.setUsername(requestVO.getUsername());
        userPO.setEmail(requestVO.getUsername());
        userPO.setPassword(PasswordHasher.hash(requestVO.getPassword()));
        userMapper.insert(userPO);
        
        log.info("New user registration successful: {}", requestVO.getUsername());
    }

    /**
     * user login (account password)
     */
    public LoginResponseVO login(LoginRequestVO requestVO, String address) {
        loginLimiter.check(requestVO.getUsername(), address);
        if (StrUtil.isBlank(requestVO.getUsername())) {
            throw new AnikAiCommonException("Account cannot be empty");
        }
        
        if (StrUtil.isBlank(requestVO.getPassword())) {
            throw new AnikAiCommonException("Password cannot be empty");
        }

        //Query user
        UserPO userPO = userMapper.selectOne(
            new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, requestVO.getUsername())
        );
        
        if (userPO == null || !PasswordHasher.matches(requestVO.getPassword(), userPO.getPassword())) {
            loginLimiter.failed(requestVO.getUsername(), address);
            throw new AnikAiCommonException("Incorrect account or password");
        }
        loginLimiter.succeeded(requestVO.getUsername(), address);
        if (PasswordHasher.isOld(userPO.getPassword())) {
            userPO.setPassword(PasswordHasher.hash(requestVO.getPassword()));
            userMapper.updateById(userPO);
        }

        // Generate token (use authorization code as JWT signing key)
                
        LoginResponseVO loginResponseVO = new LoginResponseVO();
        loginResponseVO.setUsername(userPO.getUsername());
        loginResponseVO.setToken(loginTokens.create(userPO));


        log.info("User login successful: {}", requestVO.getUsername());
        return loginResponseVO;
    }

    /**
     * Get current User info
     */
    public UserInfoVO getUserInfo() {
        UserPO userPO = UserSessionUtils.currentUserSession();
        UserInfoVO userInfoVO = new UserInfoVO();
        userInfoVO.setId(userPO.getId());
        userInfoVO.setUsername(userPO.getUsername());
        userInfoVO.setEmail(userPO.getEmail());
        userInfoVO.setRole(userPO.getRole());
        userInfoVO.setRoleName(resolveRoleName(userPO.getRole()));
        return userInfoVO;
    }

    /**
     * Get user paging list (administrator)
     */
    public PageResult<List<UserInfoVO>> getPageUserList(UserQueryVO queryVO) {
        PageDTO<UserPO> userPageDTO = new PageDTO<>(queryVO.getPage(), queryVO.getSize());
        String keyword = StrUtil.trim(queryVO.getEmail());

        LambdaQueryWrapper<UserPO> wrapper = new LambdaQueryWrapper<UserPO>().orderByDesc(UserPO::getId);
        if (StrUtil.isNotBlank(keyword)) {
            wrapper.and(w -> w.like(UserPO::getEmail, keyword).or().like(UserPO::getUsername, keyword));
        }

        PageDTO<UserPO> pageDTO = userMapper.selectPage(userPageDTO, wrapper);

        PageResult<List<UserInfoVO>> pageResult = new PageResult<>();

        List<UserInfoVO> infoVOS = pageDTO.getRecords().stream().map(userPO -> {
            UserInfoVO userInfoVO = new UserInfoVO();
            userInfoVO.setId(userPO.getId());
            userInfoVO.setUsername(userPO.getUsername());
            userInfoVO.setEmail(userPO.getEmail());
            userInfoVO.setRole(userPO.getRole());
            userInfoVO.setRoleName(resolveRoleName(userPO.getRole()));
            userInfoVO.setCreateDt(userPO.getCreateDt());
            userInfoVO.setUpdateDt(userPO.getUpdateDt());
            return userInfoVO;
        }).toList();

        pageResult.setData(infoVOS);
        pageResult.setTotal(pageDTO.getTotal());
        pageResult.setSize(pageDTO.getSize());
        pageResult.setPage(pageDTO.getCurrent());
        return pageResult;
    }

    /**
     * renewUser info (administrator) - unified renew interface
     */
    public void updateUser(Long id, UserUpdateRequestVO requestVO) {
        //1. Verify that user exists
        UserPO userPO = userMapper.selectById(id);
        if (Objects.isNull(userPO)) {
            throw new AnikAiCommonException("User does not exist");
        }
        
        // 2. Verify role validity
        if (!RoleEnum.getEnumTypeMap().containsKey(requestVO.getRole())) {
            throw new AnikAiCommonException("Invalid role");
        }
        
        //3. If renewing the mailbox, check whether the mailbox has been used by other users.
        if (StrUtil.isNotBlank(requestVO.getEmail()) 
            && !requestVO.getEmail().equals(userPO.getEmail())) {
            UserPO existUser = userMapper.selectOne(
                new LambdaQueryWrapper<UserPO>()
                    .eq(UserPO::getEmail, requestVO.getEmail())
                    .ne(UserPO::getId, id)
            );
            if (Objects.nonNull(existUser)) {
                throw new AnikAiCommonException("Email is already in use");
            }
            userPO.setEmail(requestVO.getEmail());
        }
        
        //4. renew role
        keepOneAdmin(userPO, requestVO.getRole());
        userPO.setRole(requestVO.getRole());
        
        //5. If a password is provided, renew the password
        if (StrUtil.isNotBlank(requestVO.getPassword())) {
            if (requestVO.getPassword().length() < MIN_PASSWORD) {
                throw new AnikAiCommonException("The password length cannot be less than " + MIN_PASSWORD + " characters");
            }
            userPO.setPassword(PasswordHasher.hash(requestVO.getPassword()));
        }
        
        //6. saverenew
        userMapper.updateById(userPO);
        
        log.info("Successfully updated user information: id={}, role={}, email={}", id, requestVO.getRole(), requestVO.getEmail());
    }

    /**
     * renewuser role (administrator)
     */
    public void updateUserRole(Long id, Integer role) {
        if (!RoleEnum.getEnumTypeMap().containsKey(role)) {
            throw new AnikAiCommonException("Invalid role");
        }

        UserPO userPO = userMapper.selectById(id);
        if (Objects.isNull(userPO)) {
            throw new AnikAiCommonException("User does not exist");
        }

        keepOneAdmin(userPO, role);
        userPO.setRole(role);
        userMapper.updateById(userPO);
        
        log.info("Successfully updated user role: id={}, role={}", id, role);
    }

    /**
     * User can change password by himself (need to verify old password)
     */
    public void changePassword(ChangePasswordRequestVO request) {
        if (StrUtil.length(request.getNewPassword()) < MIN_PASSWORD) {
            throw new AnikAiCommonException("The password length cannot be less than " + MIN_PASSWORD + " characters");
        }
        UserPO currentUser = UserSessionUtils.currentUserSession();
        if (!PasswordHasher.matches(request.getOldPassword(), currentUser.getPassword())) {
            throw new AnikAiCommonException("The old password is incorrect");
        }
        if (request.getOldPassword().equals(request.getNewPassword())) {
            throw new AnikAiCommonException("The new password cannot be the same as the old password");
        }
        UserPO update = new UserPO();
        update.setId(currentUser.getId());
        update.setPassword(PasswordHasher.hash(request.getNewPassword()));
        userMapper.updateById(update);
        log.info("User changed password successfully: id={}, username={}", currentUser.getId(), currentUser.getUsername());
    }

    /**
     * Reset user password (administrator)
     */
    public void resetUserPassword(Long id, String newPassword) {
        if (StrUtil.isBlank(newPassword)) {
            throw new AnikAiCommonException("Password cannot be empty");
        }

        if (newPassword.length() < MIN_PASSWORD) {
            throw new AnikAiCommonException("The password length cannot be less than " + MIN_PASSWORD + " characters");
        }

        UserPO userPO = userMapper.selectById(id);
        if (Objects.isNull(userPO)) {
            throw new AnikAiCommonException("User does not exist");
        }

        userPO.setPassword(PasswordHasher.hash(newPassword));
        userMapper.updateById(userPO);
        
        log.info("User password reset successfully: id={}, username={}", id, userPO.getUsername());
    }

    /**
     * deleteuser（administrator）
     */
    public void deleteUser(Long id) {
        UserPO userPO = userMapper.selectById(id);
        if (Objects.isNull(userPO)) {
            throw new AnikAiCommonException("User does not exist");
        }

        //deleteadministrator is not allowed
        if (RoleEnum.isAdmin(userPO.getRole())) {
            throw new AnikAiCommonException("Cannot delete administrator account");
        }

        userMapper.deleteById(id);
        
        log.info("User deleted successfully: id={}, email={}", id, userPO.getEmail());
    }

    private static String resolveRoleName(Integer roleId) {
        if (roleId == null) {
            return "-";
        }
        RoleEnum e = RoleEnum.getEnumTypeMap().get(roleId);
        if (e == null) {
            return "-";
        }
        return switch (e) {
            case ADMIN -> "administrator";
            case USER -> "Ordinary user";
        };
    }

    /** Without an administrator nobody could manage the platform any more. */
    private void keepOneAdmin(UserPO user, Integer newRole) {
        if (RoleEnum.isAdmin(user.getRole()) && !RoleEnum.isAdmin(newRole)
                && userMapper.selectCount(new LambdaQueryWrapper<UserPO>()
                        .eq(UserPO::getRole, RoleEnum.ADMIN.getRoleId())) <= 1) {
            throw new AnikAiCommonException("This is the last administrator. Make somebody else administrator first.");
        }
    }
}
