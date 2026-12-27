package com.aianik.anik.ai.model.model;

import cn.hutool.core.util.HexUtil;
import cn.hutool.crypto.Mode;
import cn.hutool.crypto.Padding;
import cn.hutool.crypto.symmetric.SM4;
import com.aianik.anik.ai.persistence.security.ServerSecrets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts the API keys of the models with AES-GCM and the secret of this server.
 * Values written by older versions (SM4 with a configured key) can still be read.
 *
 * @author opensnail
 */
@Component
public class CryptoHelper {

    private static final String PREFIX = "v2:";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SM4 old;
    private final SecureRandom random = new SecureRandom();

    public CryptoHelper(ServerSecrets secrets,
                        @Value("${anik-ai.crypto.secret-key}") String oldKey,
                        @Value("${anik-ai.crypto.iv}") String oldIv) {
        this.key = new SecretKeySpec(secrets.key("model-api-keys"), "AES");
        this.old = new SM4(Mode.CBC, Padding.PKCS5Padding, HexUtil.decodeHex(oldKey), HexUtil.decodeHex(oldIv));
    }

    public String encrypt(String plaintext) {
        if (!StringUtils.hasText(plaintext)) {
            return "";
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] data = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + data.length).put(iv).put(data).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public String decrypt(String ciphertext) {
        if (!StringUtils.hasText(ciphertext)) {
            return "";
        }
        if (!ciphertext.startsWith(PREFIX)) {
            return old.decryptStr(ciphertext);
        }
        try {
            byte[] all = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_LENGTH));
            return new String(cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(
                    "The API key was saved with another server secret. Enter the key again.", e);
        }
    }
}
