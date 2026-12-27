package com.aianik.anik.ai.starter;

import cn.hutool.core.util.HexUtil;
import cn.hutool.crypto.Mode;
import cn.hutool.crypto.Padding;
import cn.hutool.crypto.symmetric.SM4;
import com.aianik.anik.ai.common.grpc.auto.GrpcAnikAiRequest;
import com.aianik.anik.ai.common.grpc.auto.GrpcAnikAiResult;
import com.aianik.anik.ai.common.grpc.auto.Metadata;
import com.aianik.anik.ai.common.grpc.handler.GrpcHandlerRequest;
import com.aianik.anik.ai.common.grpc.handler.GrpcRequestDispatcher;
import com.aianik.anik.ai.common.grpc.handler.GrpcRequestHandler;
import com.aianik.anik.ai.model.model.CryptoHelper;
import com.aianik.anik.ai.persistence.security.PasswordHasher;
import com.aianik.anik.ai.persistence.security.ServerSecrets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityTest {

    private static final String OLD_KEY = "0123456789abcdef0123456789abcdef";
    private static final String OLD_IV = "fedcba9876543210fedcba9876543210";

    @TempDir
    Path dir;

    private ServerSecrets secrets(String configured) {
        ServerSecrets secrets = new ServerSecrets(configured, dir.toString());
        ReflectionTestUtils.invokeMethod(secrets, "load");
        return secrets;
    }

    @Test
    void passwords() {
        String hash = PasswordHasher.hash("correct horse");
        assertTrue(PasswordHasher.matches("correct horse", hash));
        assertFalse(PasswordHasher.matches("Correct horse", hash));
        assertNotEquals(hash, PasswordHasher.hash("correct horse"));
        String old = "8a739c44d0d0d134fda754cace8c06a63f0d9df431238efba4972329f5ec8346";
        assertTrue(PasswordHasher.isOld(old) && PasswordHasher.matches("123456", old));
        assertFalse(PasswordHasher.matches(old, old));
    }

    @Test
    void secretIsCreatedOnceAndPrivate() throws Exception {
        byte[] first = secrets("").key("login");
        assertArrayEquals(first, secrets("").key("login"));
        assertFalse(java.util.Arrays.equals(first, secrets("").key("other")));
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                Files.getPosixFilePermissions(dir.resolve("secret.key"))));
        assertThrows(RuntimeException.class, () -> secrets("short"));
    }

    @Test
    void apiKeysAreEncryptedAndOldOnesStillReadable() {
        CryptoHelper crypto = new CryptoHelper(secrets(""), OLD_KEY, OLD_IV);
        String saved = crypto.encrypt("sk-abc");
        assertNotEquals(saved, crypto.encrypt("sk-abc"));
        assertEquals("sk-abc", crypto.decrypt(saved));
        String old = new SM4(Mode.CBC, Padding.PKCS5Padding, HexUtil.decodeHex(OLD_KEY), HexUtil.decodeHex(OLD_IV))
                .encryptBase64("sk-old");
        assertEquals("sk-old", crypto.decrypt(old));
        CryptoHelper other = new CryptoHelper(secrets("another-secret-another-secret-123456"), OLD_KEY, OLD_IV);
        assertThrows(IllegalStateException.class, () -> other.decrypt(saved));
    }

    /** The generated classes were broken by a rename once, so that no message could be built. */
    @Test
    void messagesSurviveTheWire() throws Exception {
        GrpcAnikAiRequest request = GrpcAnikAiRequest.newBuilder().setReqId(3).setBody("{}")
                .setMetadata(Metadata.newBuilder().setUri("/beat").putHeaders("token", "t")).build();
        assertEquals(request, GrpcAnikAiRequest.parseFrom(request.toByteArray()));
    }

    @Test
    void withoutPermissionNoHandlerRuns() {
        GrpcRequestHandler handler = new GrpcRequestHandler() {
            @Override
            public boolean supports(String uri) {
                return true;
            }

            @Override
            public GrpcAnikAiResult handle(GrpcHandlerRequest request) {
                return GrpcAnikAiResult.newBuilder().setStatus(1).build();
            }
        };
        assertEquals(0, new GrpcRequestDispatcher(List.of(handler), List.of(), List.of())
                .dispatchUnary(1, "/x", Map.of(), "").getStatus());
        GrpcRequestDispatcher guarded = new GrpcRequestDispatcher(List.of(handler), List.of(),
                List.of(request -> "good".equals(request.getToken())));
        assertEquals(0, guarded.dispatchUnary(1, "/x", Map.of("token", "bad"), "").getStatus());
        assertEquals(1, guarded.dispatchUnary(1, "/x", Map.of("token", "good"), "").getStatus());
    }
}
