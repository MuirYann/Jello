package com.mentalfrostbyte.jello.util.client.music.netease;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

   
                                                                           
  
                                                                                             
                                                                                           
                                                                               
   
public final class NeteaseCrypto {
    private static final String PRESET_KEY = "0CoJUm6Qyw8W8jud";
    private static final String IV = "0102030405060708";
    private static final String MODULUS =
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725"
                    + "152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ec"
                    + "bda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cf"
                    + "e4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7";
    private static final String PUB_EXPONENT = "10001";
    private static final String BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private NeteaseCrypto() {
    }

       
                                                                                         
       
    public static String[] weapiEncrypt(String json) {
        String secretKey = randomKey(16);
        String params = aesEncrypt(aesEncrypt(json, PRESET_KEY), secretKey);
        String encSecKey = rsaEncrypt(reverse(secretKey));
        return new String[]{params, encSecKey};
    }

    private static String randomKey(int length) {
        StringBuilder builder = new StringBuilder(length);

        for (int i = 0; i < length; i++) {
            builder.append(BASE62.charAt(RANDOM.nextInt(BASE62.length())));
        }

        return builder.toString();
    }

    private static String reverse(String value) {
        return new StringBuilder(value).reverse().toString();
    }

    private static String aesEncrypt(String text, String key) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec(IV.getBytes(StandardCharsets.UTF_8))
            );
            byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not encrypt the NetEase payload", exception);
        }
    }

    private static String rsaEncrypt(String reversedKey) {
        BigInteger text = new BigInteger(1, reversedKey.getBytes(StandardCharsets.UTF_8));
        BigInteger modulus = new BigInteger(MODULUS, 16);
        BigInteger exponent = new BigInteger(PUB_EXPONENT, 16);
        String hex = text.modPow(exponent, modulus).toString(16);

        StringBuilder builder = new StringBuilder(hex);

        while (builder.length() < 256) {
            builder.insert(0, '0');
        }

        return builder.toString();
    }

    public static String md5Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);

            for (byte value : bytes) {
                builder.append(String.format("%02x", value));
            }

            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("MD5 is not available", exception);
        }
    }
}
