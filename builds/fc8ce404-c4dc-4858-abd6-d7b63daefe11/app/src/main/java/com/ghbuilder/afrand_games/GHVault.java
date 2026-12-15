package com.ghbuilder.afrand_games;

import android.content.Context;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class GHVault {
    private static final byte[] KA = new byte[]{-101,89,-115,22,-52,114,-81,-18,-43,-61,-58,-79,-90,90,106,35,-127,95,24,23,-85,-82,95,20,64,-104,119,52,-72,116,59,-96};
    private static final byte[] KB = new byte[]{-88,66,105,10,81,-68,82,48,-56,28,92,124,84,-31,-91,126,103,-72,-88,1,-14,-107,-110,-16,96,-22,20,-119,36,-55,-55,80};
    private static final byte[] SA = new byte[]{3,94,-83,88,-92,-37,53,-13,43,95,-43,-97,-83,94,-21,91};
    private static final byte[] SB = new byte[]{13,121,-43,49,53,15,-48,81,60,-76,-45,121,-117,91,68,-70};
    private static final byte[][] ST = new byte[][]{
        new byte[]{-31,79,13,-109,-19,98,93,118,61,-126,123,-38},
        new byte[]{-80,-95,118,-125,98,17,36,101,-70,118,123,17,-85,-78,-125,105,47,-66,60,-110,6,121,89,-32,-43,-8,-113,-61,-71,-94,89,103,-3,-76,96,-104,-7,44},
        new byte[]{27,-31,-20,28,-6,95,-116,-46,88,74,74,-116,-47,-119,69,100,92,-6,-36},
        new byte[]{86,-60,-57,28,110,102,39},
        new byte[]{61,-43,-69,89,50,122,69},
        new byte[]{-88,-6,25,116,69,33,61,43,41,119,-82,-54,34,68,12,-1,-89,118,-62,-42,-48,-120,-49,52,17,-112,86,-60,-20,105,24,26,-31,-103,-12,8,117,25,51,32,-65,-40,-82,75,82,79,70,104,-101,-42,-46,-47}
    };

    static final class AssetHit {
        final InputStream stream;
        final String path;
        AssetHit(InputStream stream, String path) {
            this.stream = stream;
            this.path = path;
        }
    }

    private static byte[] k() {
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            out[i] = (byte) ((KA[i] & 0xff) ^ (KB[i] & 0xff) ^ ((i * 37 + 46) & 0xff));
        }
        return out;
    }

    private static byte[] pSalt() {
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (byte) ((SA[i] & 0xff) ^ (SB[i] & 0xff) ^ ((i * 53 + 74) & 0xff));
        }
        return out;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte value : b) {
            int v = value & 0xff;
            if (v < 16) sb.append('0');
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }

    static String s(int idx) {
        if (idx < 0 || idx >= ST.length) return "";
        byte[] enc = ST[idx];
        if (enc.length == 0) return "";
        try {
            byte[] key = k();
            byte[] salt = pSalt();
            byte[] header = new byte[key.length + salt.length + 8];
            System.arraycopy(key, 0, header, 0, key.length);
            System.arraycopy(salt, 0, header, key.length, salt.length);
            int idxOff = key.length + salt.length;
            header[idxOff] = (byte) ((idx >>> 24) & 0xff);
            header[idxOff + 1] = (byte) ((idx >>> 16) & 0xff);
            header[idxOff + 2] = (byte) ((idx >>> 8) & 0xff);
            header[idxOff + 3] = (byte) (idx & 0xff);

            byte[] plain = new byte[enc.length];
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            int pos = 0;
            int blk = 0;
            while (pos < enc.length) {
                header[idxOff + 4] = (byte) ((blk >>> 24) & 0xff);
                header[idxOff + 5] = (byte) ((blk >>> 16) & 0xff);
                header[idxOff + 6] = (byte) ((blk >>> 8) & 0xff);
                header[idxOff + 7] = (byte) (blk & 0xff);
                md.reset();
                byte[] pad = md.digest(header);
                int take = Math.min(32, enc.length - pos);
                for (int i = 0; i < take; i++) {
                    plain[pos + i] = (byte) ((enc[pos + i] & 0xff) ^ (pad[i] & 0xff));
                }
                pos += take;
                blk++;
            }
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static InputStream openExact(Context ctx, String relPath) {
        try {
            String saltHex = hex(pSalt());
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((saltHex + ":" + relPath).getBytes(StandardCharsets.UTF_8));
            String entry = "v/" + hex(digest) + ".bin";
            try (InputStream is = ctx.getAssets().open(entry)) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
                byte[] blob = baos.toByteArray();
                if (blob.length <= 12) return null;
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k(), "AES"), new GCMParameterSpec(128, blob, 0, 12));
                byte[] plain = cipher.doFinal(blob, 12, blob.length - 12);
                return new ByteArrayInputStream(plain);
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    static AssetHit openAsset(Context ctx, String rawPath) {
        String p = rawPath == null ? "" : rawPath.replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        if (p.contains("..")) return null;
        if (p.isEmpty() || p.endsWith("/")) p = p + "index.html";

        InputStream exact = openExact(ctx, p);
        if (exact != null) return new AssetHit(exact, p);

        if (!p.contains(".")) {
            String nested = p + "/index.html";
            InputStream sub = openExact(ctx, nested);
            if (sub != null) return new AssetHit(sub, nested);
            InputStream spa = openExact(ctx, "index.html");
            if (spa != null) return new AssetHit(spa, "index.html");
        }
        return null;
    }

    static String mime(String path) {
        String low = path == null ? "" : path.toLowerCase(Locale.US);
        if (low.endsWith(".html") || low.endsWith(".htm")) return "text/html";
        if (low.endsWith(".js") || low.endsWith(".mjs")) return "application/javascript";
        if (low.endsWith(".css")) return "text/css";
        if (low.endsWith(".json") || low.endsWith(".map")) return "application/json";
        if (low.endsWith(".svg")) return "image/svg+xml";
        if (low.endsWith(".png")) return "image/png";
        if (low.endsWith(".jpg") || low.endsWith(".jpeg")) return "image/jpeg";
        if (low.endsWith(".webp")) return "image/webp";
        if (low.endsWith(".gif")) return "image/gif";
        if (low.endsWith(".ico")) return "image/x-icon";
        if (low.endsWith(".woff2")) return "font/woff2";
        if (low.endsWith(".woff")) return "font/woff";
        if (low.endsWith(".ttf")) return "font/ttf";
        if (low.endsWith(".mp3")) return "audio/mpeg";
        if (low.endsWith(".ogg")) return "audio/ogg";
        if (low.endsWith(".wav")) return "audio/wav";
        if (low.endsWith(".mp4")) return "video/mp4";
        if (low.endsWith(".webm")) return "video/webm";
        if (low.endsWith(".wasm")) return "application/wasm";
        if (low.endsWith(".xml")) return "application/xml";
        if (low.endsWith(".txt") || low.endsWith(".md")) return "text/plain";
        return "application/octet-stream";
    }

    static String encoding(String mime) {
        if (mime != null && (mime.startsWith("text/") || "application/javascript".equals(mime)
                || "application/json".equals(mime) || "image/svg+xml".equals(mime) || "application/xml".equals(mime))) {
            return "UTF-8";
        }
        return null;
    }
}
