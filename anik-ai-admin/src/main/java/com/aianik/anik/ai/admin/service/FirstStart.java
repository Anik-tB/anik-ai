package com.aianik.anik.ai.admin.service;

import com.aianik.anik.ai.admin.enums.RoleEnum;
import com.aianik.anik.ai.common.enums.rag.StoreInstanceTypeEnum;
import com.aianik.anik.ai.common.enums.store.StoreCategoryEnum;
import com.aianik.anik.ai.persistence.admin.mapper.StoreInstanceMapper;
import com.aianik.anik.ai.persistence.admin.mapper.UserMapper;
import com.aianik.anik.ai.persistence.admin.po.StoreInstancePO;
import com.aianik.anik.ai.persistence.app.mapper.AppMapper;
import com.aianik.anik.ai.persistence.app.po.AppPO;
import com.aianik.anik.ai.persistence.admin.po.UserPO;
import com.aianik.anik.ai.persistence.security.PasswordHasher;
import com.aianik.anik.ai.persistence.security.ServerSecrets;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates what a new installation needs: an administrator with an own password, a vector store and,
 * if configured, the app for an agent node.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FirstStart implements ApplicationRunner {

    private static final String OLD_DEFAULT_PASSWORD = "123456";

    private final UserMapper userMapper;
    private final StoreInstanceMapper storeInstanceMapper;
    private final AppMapper appMapper;
    private final ServerSecrets secrets;

    @Value("${anik-ai.security.admin-password:}")
    private String adminPassword;

    @Value("${anik-ai.bootstrap.app-id:}")
    private String appId;

    @Value("${anik-ai.bootstrap.app-token:}")
    private String appToken;

    @Override
    public void run(ApplicationArguments args) throws IOException {
        administrator();
        vectorStore();
        app();
    }

    private void administrator() throws IOException {
        Path note = secrets.dataDir().resolve("initial-admin-password.txt");
        UserPO admin = userMapper.selectOne(new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, "admin"));
        if (admin == null) {
            if (userMapper.selectCount(new LambdaQueryWrapper<UserPO>()
                    .eq(UserPO::getRole, RoleEnum.ADMIN.getRoleId())) > 0) {
                return;
            }
            admin = new UserPO();
            admin.setUsername("admin");
            admin.setRole(RoleEnum.ADMIN.getRoleId());
            admin.setPassword(PasswordHasher.hash(firstPassword(note)));
            userMapper.insert(admin);
        } else if (PasswordHasher.matches(OLD_DEFAULT_PASSWORD, admin.getPassword())) {
            log.warn("The administrator still had the public default password. It was replaced.");
            admin.setPassword(PasswordHasher.hash(firstPassword(note)));
            userMapper.updateById(admin);
        } else if (Files.exists(note)
                && !PasswordHasher.matches(Files.readString(note).trim(), admin.getPassword())) {
            // The administrator chose another password, the note is of no use any more
            Files.delete(note);
        }
    }

    private String firstPassword(Path note) throws IOException {
        if (adminPassword != null && !adminPassword.isBlank()) {
            if (adminPassword.length() < 8) {
                throw new IllegalStateException("ANIK_AI_ADMIN_PASSWORD needs at least 8 characters");
            }
            return adminPassword;
        }
        String password = PasswordHasher.randomPassword();
        Files.deleteIfExists(note);
        ServerSecrets.writePrivate(note, password + "\n");
        log.warn("First login: user \"admin\", the password is in {}", note.toAbsolutePath());
        return password;
    }

    private void vectorStore() {
        Integer category = StoreCategoryEnum.VECTOR_STORE.getCategory();
        if (storeInstanceMapper.selectCount(new LambdaQueryWrapper<StoreInstancePO>()
                .eq(StoreInstancePO::getCategory, category)) == 0) {
            StoreInstancePO store = new StoreInstancePO();
            store.setName("Built-in vector store");
            store.setCategory(category);
            store.setType(StoreInstanceTypeEnum.BUILT_IN.getType());
            store.setConfig("{}");
            store.setStatus(1);
            store.setIsDefault(true);
            storeInstanceMapper.insert(store);
        }
    }

    private void app() {
        if (appId == null || appId.isBlank()) {
            return;
        }
        if (appToken == null || appToken.length() < 20) {
            throw new IllegalStateException("ANIK_AI_BOOTSTRAP_APP_TOKEN needs at least 20 characters");
        }
        if (appMapper.selectCount(new LambdaQueryWrapper<AppPO>().eq(AppPO::getAppId, appId)) == 0) {
            appMapper.insert(AppPO.builder().appId(appId).appName(appId).token(appToken)
                    .routeStrategy("LEAST_LOAD").status(1).build());
            log.info("Created the app {}", appId);
        }
    }
}
