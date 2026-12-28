package com.rocketgod.mayhem.core.pager;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Explicit local block-cipher conversion. Keys are never stored or returned. */
public final class PagerCipher {
    public static final String[] MODES = {
        "AES-CBC", "AES-CTR", "AES-ECB", "AES-GCM", "AES-CFB", "AES-OFB", "3DES-CBC"
    };
    public static final class Result {
        public final byte[] bytes;
        public final String note;
        private Result(byte[] bytes, String note) { this.bytes = bytes; this.note = note; }
    }
    private PagerCipher() {}

    public static Result decrypt(byte[] data, String mode, byte[] key, byte[] iv) throws GeneralSecurityException {
        return run(false, data, mode, key, iv);
    }

    public static Result encrypt(byte[] data, String mode, byte[] key, byte[] iv) throws GeneralSecurityException {
        return run(true, data, mode, key, iv);
    }

    private static Result run(boolean encrypt, byte[] data, String mode, byte[] key, byte[] iv) throws GeneralSecurityException {
        if (data == null) throw new IllegalArgumentException("No data.");
        String m = mode == null ? "" : mode.trim().toUpperCase(Locale.ROOT);
        if (m.equals("AES-CBC") || m.equals("AES-CTR") || m.equals("AES-ECB") ||
            m.equals("AES-GCM") || m.equals("AES-CFB") || m.equals("AES-OFB")) {
            if (key == null || !(key.length == 16 || key.length == 24 || key.length == 32))
                throw new IllegalArgumentException("AES needs a 16, 24 or 32-byte key.");
            return aesRun(encrypt, data, m, key, iv);
        }
        if (m.equals("3DES-CBC") || m.equals("DES-EDE3-CBC")) {
            if (key == null || !(key.length == 16 || key.length == 24))
                throw new IllegalArgumentException("3DES needs a 16 or 24-byte key.");
            if (key.length == 16) {
                byte[] full = Arrays.copyOf(key, 24);
                System.arraycopy(key, 0, full, 16, 8);
                key = full;
            }
            return blockRun(encrypt, data, "3DES-CBC", "DESede",
                "DESede/CBC/PKCS5Padding", "DESede/CBC/NoPadding", key, iv, 8, true);
        }
        throw new IllegalArgumentException("Choose a supported cipher mode.");
    }

    private static Result aesRun(boolean encrypt, byte[] data, String m, byte[] key, byte[] iv) throws GeneralSecurityException {
        String name = m.substring(4);
        String label = "AES-" + (key.length * 8) + "-" + name;
        if (name.equals("ECB")) {
            return blockRun(encrypt, data, label, "AES",
                "AES/ECB/PKCS5Padding", "AES/ECB/NoPadding", key, iv, 16, false);
        }
        if (name.equals("GCM")) {
            byte[] nonce = iv == null ? new byte[0] : iv;
            boolean zero = nonce.length == 0;
            if (encrypt && zero) throw new IllegalArgumentException("GCM encryption needs an explicit IV/nonce.");
            if (zero) nonce = new byte[12];
            else if (nonce.length > 16) throw new IllegalArgumentException("GCM IV/nonce must be 1 to 16 bytes.");
            if (!encrypt && data.length < 16) throw new IllegalArgumentException("GCM input is shorter than the 16-byte tag.");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] out = c.doFinal(data);
            String note = label + " · no padding" + (zero ? " · zero nonce" : "") +
                (encrypt ? " · tag appended" : " · tag checked");
            return new Result(out, note);
        }
        if (name.equals("CBC")) {
            return blockRun(encrypt, data, label, "AES",
                "AES/CBC/PKCS5Padding", "AES/CBC/NoPadding", key, iv, 16, true);
        }
        byte[] vec = iv == null ? new byte[0] : iv;
        boolean zero = vec.length == 0;
        if (zero) vec = new byte[16];
        else if (vec.length != 16) throw new IllegalArgumentException("AES-" + name + " needs a 16-byte IV.");
        Cipher c = Cipher.getInstance("AES/" + name + "/NoPadding");
        c.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
            new SecretKeySpec(key, "AES"), new IvParameterSpec(vec));
        byte[] out = c.doFinal(data);
        return new Result(out, label + " · no padding" + (zero ? " · zero IV" : ""));
    }

    private static Result blockRun(boolean encrypt, byte[] data, String label, String keyAlgorithm,
            String padded, String raw, byte[] key, byte[] iv, int block, boolean usesIv) throws GeneralSecurityException {
        byte[] vec = new byte[0];
        boolean zero = false;
        if (usesIv) {
            vec = iv == null ? new byte[0] : iv;
            zero = vec.length == 0;
            if (zero) vec = new byte[block];
            else if (vec.length != block) throw new IllegalArgumentException(label + " needs a " + block + "-byte IV.");
        }
        String extra = usesIv && zero ? " · zero IV" : "";
        if (encrypt) {
            Cipher c = Cipher.getInstance(padded);
            init(c, Cipher.ENCRYPT_MODE, key, keyAlgorithm, usesIv, vec);
            return new Result(c.doFinal(data), label + " · PKCS#7 padding" + extra);
        }
        if (data.length == 0 || data.length % block != 0)
            throw new IllegalArgumentException(label + " ciphertext length must be a multiple of " + block + " bytes.");
        try {
            Cipher c = Cipher.getInstance(padded);
            init(c, Cipher.DECRYPT_MODE, key, keyAlgorithm, usesIv, vec);
            return new Result(c.doFinal(data), label + " · PKCS#7 padding" + extra);
        } catch (BadPaddingException ex) {
            Cipher c = Cipher.getInstance(raw);
            init(c, Cipher.DECRYPT_MODE, key, keyAlgorithm, usesIv, vec);
            byte[] out = c.doFinal(data);
            int end = out.length;
            while (end > 0 && out[end - 1] == 0) end--;
            String note = label + " · padding check failed · no-padding fallback" + extra;
            if (end < out.length) {
                out = Arrays.copyOf(out, end);
                note += " · trailing zero bytes trimmed";
            }
            return new Result(out, note);
        }
    }

    private static void init(Cipher c, int opmode, byte[] key, String keyAlgorithm,
            boolean usesIv, byte[] vec) throws GeneralSecurityException {
        SecretKeySpec spec = new SecretKeySpec(key, keyAlgorithm);
        if (usesIv) c.init(opmode, spec, new IvParameterSpec(vec));
        else c.init(opmode, spec);
    }
}
