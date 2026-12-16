package net.gsantner.markor.ai_assistant;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

public final class DiagramCacheHelper {
    private static final int MAX_CACHE_FILES = 200;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private DiagramCacheHelper() {
    }

    public static String cacheKey(final String texDocument) {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(texDocument.getBytes(UTF_8));
            final StringBuilder key = new StringBuilder(digest.length * 2);
            for (final byte value : digest) {
                key.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            }
            return key.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public static File cacheDirectory(final File appCacheDirectory) {
        return new File(appCacheDirectory, "markor_diagram_cache");
    }

    public static String read(final File appCacheDirectory, final String key) {
        final File file = cacheFile(appCacheDirectory, key);
        if (!file.isFile()) {
            return null;
        }
        try (FileInputStream input = new FileInputStream(file)) {
            final byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                final int count = input.read(bytes, offset, bytes.length - offset);
                if (count <= 0) {
                    return null;
                }
                offset += count;
            }
            file.setLastModified(System.currentTimeMillis());
            final String value = DiagramSourceHelper.normalizeSvg(new String(bytes, UTF_8));
            if (!value.toLowerCase(java.util.Locale.ROOT).contains("<svg")
                    || !value.toLowerCase(java.util.Locale.ROOT).contains("</svg>")) {
                file.delete();
                return null;
            }
            return value;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    public static void write(final File appCacheDirectory, final String key, final String svg) throws IOException {
        final File directory = cacheDirectory(appCacheDirectory);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create diagram cache directory");
        }
        final File target = cacheFile(appCacheDirectory, key);
        final File temporary = new File(directory, key + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(svg.getBytes(UTF_8));
                output.getFD().sync();
            }
        } catch (IOException exception) {
            temporary.delete();
            throw exception;
        }
        if (!temporary.renameTo(target)) {
            if (!temporary.delete()) {
                throw new IOException("Unable to clean temporary diagram cache file");
            }
            throw new IOException("Unable to save diagram cache file");
        }
        trim(directory);
    }

    private static File cacheFile(final File appCacheDirectory, final String key) {
        return new File(cacheDirectory(appCacheDirectory), key + ".svg");
    }

    private static void trim(final File directory) {
        final File[] files = directory.listFiles((dir, name) -> name.endsWith(".svg"));
        if (files == null || files.length <= MAX_CACHE_FILES) {
            return;
        }
        Arrays.sort(files, (left, right) -> {
            final long leftModified = left.lastModified();
            final long rightModified = right.lastModified();
            return leftModified < rightModified ? -1 : (leftModified == rightModified ? 0 : 1);
        });
        for (int i = 0; i < files.length - MAX_CACHE_FILES; i++) {
            // Cache pruning is best-effort; a failed deletion must not fail rendering.
            files[i].delete();
        }
    }
}
