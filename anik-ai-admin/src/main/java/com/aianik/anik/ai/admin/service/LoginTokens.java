package com.aianik.anik.ai.admin.service;

import com.aianik.anik.ai.admin.dto.AudienceDTO;
import com.aianik.anik.ai.common.execption.AnikAiAuthenticationException;
import com.aianik.anik.ai.common.util.JsonUtil;
import com.aianik.anik.ai.persistence.admin.mapper.UserMapper;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.persistence.security.ServerSecrets;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Login tokens. They are signed with the secret of the server together with the password hash:
 * nobody can make one without the secret, and a new password ends all old logins.
 */
@Component
@RequiredArgsConstructor
public class LoginTokens {

    public static final Duration VALID_FOR = Duration.ofDays(7);

    private final ServerSecrets secrets;
    private final UserMapper userMapper;

    public String create(UserPO user) {
        AudienceDTO audience = new AudienceDTO();
        audience.setUsername(user.getUsername());
        return JWT.create()
                .withExpiresAt(Instant.now().plus(VALID_FOR))
                .withAudience(JsonUtil.toJsonString(audience))
                .sign(algorithm(user));
    }

    public UserPO verify(String token) {
        try {
            DecodedJWT jwt = JWT.decode(token);
            AudienceDTO audience = jwt.getAudience() == null || jwt.getAudience().isEmpty()
                    ? null : JsonUtil.parseObject(jwt.getAudience().get(0), AudienceDTO.class);
            UserPO user = audience == null || audience.getUsername() == null ? null : userMapper.selectOne(
                    new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, audience.getUsername()));
            if (user == null) {
                throw new AnikAiAuthenticationException("Not logged in or your login has expired");
            }
            JWT.require(algorithm(user)).build().verify(token);
            return user;
        } catch (TokenExpiredException e) {
            throw new AnikAiAuthenticationException("Login has expired, please log in again");
        } catch (AnikAiAuthenticationException e) {
            throw e;
        } catch (JWTVerificationException e) {
            throw new AnikAiAuthenticationException("Not logged in or your login has expired");
        } catch (RuntimeException e) {
            throw new AnikAiAuthenticationException("Authentication failed");
        }
    }

    private Algorithm algorithm(UserPO user) {
        return Algorithm.HMAC256(secrets.key("login:" + user.getId() + ":" + user.getPassword()));
    }
}
