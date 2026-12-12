package com.arrowdatatech.adt_production_report.payroll;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

/** AES-256-GCM; key supplied outside source control. Random nonce and employee-bound AAD. */
public final class BankAccountCrypto {
    private BankAccountCrypto() {}
    public static byte[] key(String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded == null ? "" : encoded);
        if (bytes.length != 32) throw new IllegalArgumentException("Bank encryption key must be 32 bytes (Base64).");
        return bytes;
    }
    public static String encrypt(String account, byte[] key, UUID employee) {
        try {
            byte[] nonce = new byte[12]; new SecureRandom().nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(employee.toString().getBytes(StandardCharsets.UTF_8));
            return "v1:"+Base64.getEncoder().encodeToString(nonce)+":"+Base64.getEncoder().encodeToString(cipher.doFinal(account.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) { throw new IllegalStateException("Bank account encryption failed."); }
    }
    // Reserved for a future authorized bank adapter. Never expose plaintext through a controller.
    static String decrypt(String encoded, byte[] key, UUID employee) {
        try {
            String[] parts=encoded.split(":",-1);
            if(parts.length!=3 || !parts[0].equals("v1")) throw new IllegalArgumentException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Base64.getDecoder().decode(parts[1])));
            cipher.updateAAD(employee.toString().getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[2])),StandardCharsets.UTF_8);
        } catch(Exception ex) { throw new IllegalStateException("Bank account decryption failed."); }
    }
}
