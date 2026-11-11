package com.finwise.plaid;

import com.finwise.config.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Mã hóa access_token Plaid bằng AES-256-GCM (IV 12 byte ngẫu nhiên, lưu "v1:" + base64(iv|ciphertext)).
 * Khóa lấy từ {@code app.plaid.token-key} (base64 32 byte); trống thì suy ra từ JWT_SECRET (chỉ dùng khi dev).
 * Tiền tố phiên bản cho phép xoay khóa sau này.
 */
@Component
public class TokenVault {

    private static final String PREFIX = "v1:";
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public TokenVault(AppProperties props) {
        try {
            byte[] raw;
            String configured = props.getPlaid().getTokenKey();
            if (configured != null && !configured.isBlank()) {
                raw = Base64.getDecoder().decode(configured.trim());
                if (raw.length != 32) {
                    throw new IllegalStateException("PLAID_TOKEN_KEY phải là 32 byte (base64)");
                }
            } else {
                raw = MessageDigest.getInstance("SHA-256").digest(("plaid-token:" + props.getJwt().getSecret()).getBytes(StandardCharsets.UTF_8));
            }
            this.key = new SecretKeySpec(raw, "AES");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (Exception e) {
            throw new IllegalStateException("Không mã hóa được token", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Không giải mã được token");
        }
    }
}
