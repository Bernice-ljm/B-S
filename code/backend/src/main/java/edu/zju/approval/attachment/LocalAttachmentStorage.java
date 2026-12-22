package edu.zju.approval.attachment;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.time.Instant;
import java.util.List;

public final class LocalAttachmentStorage {
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    private final Path configuredRoot;

    public LocalAttachmentStorage(Path root) {
        this.configuredRoot = root.toAbsolutePath().normalize();
    }

    public StoredFile store(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw invalid();
        }
        if (file.getSize() > MAX_BYTES) {
            throw new AttachmentException(AttachmentException.Reason.TOO_LARGE,
                    "attachment exceeds the 10 MB limit");
        }
        String originalName = safeDisplayName(file.getOriginalFilename());
        String extension = extension(originalName);
        String declaredMime = file.getContentType();
        byte[] bytes = file.getBytes();
        if (bytes.length == 0) {
            throw invalid();
        }
        if (bytes.length > MAX_BYTES) {
            throw new AttachmentException(AttachmentException.Reason.TOO_LARGE,
                    "attachment exceeds the 10 MB limit");
        }
        DetectedType type = detect(bytes);
        boolean extensionMatches = type != null && (type.extension.equals(extension)
                || ("image/jpeg".equals(type.mime) && ".jpeg".equals(extension)));
        if (type == null || !type.mime.equalsIgnoreCase(declaredMime) || !extensionMatches) {
            throw invalid();
        }
        String key = UUID.randomUUID() + type.extension;
        Path root = root();
        Path destination = resolve(key, root);
        Path temporary = temporary(root);
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, destination);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return new StoredFile(key, originalName, type.mime, bytes.length, sha256(bytes));
    }

    public String copy(String sourceKey, long expectedSize, String expectedSha256) throws IOException {
        Path root = root();
        Path source = resolve(sourceKey, root);
        byte[] bytes = Files.readAllBytes(source);
        if (bytes.length == 0 || bytes.length > MAX_BYTES || bytes.length != expectedSize
                || !sha256(bytes).equals(expectedSha256)) {
            throw new IOException("source attachment integrity mismatch");
        }
        String key = UUID.randomUUID() + extension(sourceKey);
        Path target = resolve(key, root);
        Path temporary = temporary(root);
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return key;
    }

    public Path path(String key) throws IOException {
        return resolve(key, root());
    }

    public void delete(String key) throws IOException {
        Files.deleteIfExists(resolve(key, root()));
    }

    public void deleteGenerated(String key) throws IOException {
        delete(key);
    }
    public List<String> findGeneratedBefore(Instant cutoff, int limit) throws IOException {
        try (var paths = Files.list(root())) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("[0-9a-fA-F-]{36}\\.(pdf|jpg|png)"))
                    .filter(path -> {
                        try {
                            return Files.getLastModifiedTime(path).toInstant().isBefore(cutoff);
                        } catch (IOException ex) {
                            return false;
                        }
                    })
                    .sorted().limit(limit).map(path -> path.getFileName().toString()).toList();
        }
    }

    private Path root() throws IOException {
        Files.createDirectories(configuredRoot);
        return configuredRoot.toRealPath();
    }
    private static Path resolve(String key, Path root) throws IOException {
        if (key == null || !key.matches("[0-9a-fA-F-]{36}\\.(pdf|jpg|png)")) {
            throw new IOException("invalid generated attachment key");
        }
        Path resolved = root.resolve(key).normalize();
        if (!resolved.getParent().equals(root)) {
            throw new IOException("attachment path escaped its root");
        }
        return resolved;
    }
    private static Path temporary(Path root) throws IOException {
        Path resolved = root.resolve("." + UUID.randomUUID() + ".upload.tmp").normalize();
        if (!resolved.getParent().equals(root)) {
            throw new IOException("temporary path escaped its root");
        }
        return resolved;
    }
    private static String extension(String name) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
    }
    static String safeDisplayName(String value) {
        if (value == null || value.isBlank() || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
            throw invalid();
        }
        String basename = value.replaceAll("[\\p{Cntrl}]", "_").trim();
        if (basename.isEmpty() || basename.length() > 255 || basename.equals(".") || basename.equals("..")) {
            throw invalid();
        }
        return basename;
    }
    private static DetectedType detect(byte[] bytes) {
        if (starts(bytes, new byte[]{'%', 'P', 'D', 'F', '-'}) && containsNearEnd(bytes, "%%EOF".getBytes()))
            return new DetectedType("application/pdf", ".pdf");
        if (starts(bytes, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff})
                && bytes.length >= 2 && bytes[bytes.length - 2] == (byte) 0xff && bytes[bytes.length - 1] == (byte) 0xd9)
            return new DetectedType("image/jpeg", ".jpg");
        byte[] pngEnd = new byte[]{0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xae, 0x42, 0x60, (byte) 0x82};
        if (starts(bytes, new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}) && ends(bytes, pngEnd))
            return new DetectedType("image/png", ".png");
        return null;
    }
    private static boolean starts(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
    private static boolean ends(byte[] bytes, byte[] suffix) {
        if (bytes.length < suffix.length) {
            return false;
        }
        for (int i = 0; i < suffix.length; i++) {
            if (bytes[bytes.length - suffix.length + i] != suffix[i]) {
                return false;
            }
        }
        return true;
    }
    private static boolean containsNearEnd(byte[] bytes, byte[] value) {
        int start = Math.max(0, bytes.length - 1024);
        outer: for (int i = start; i <= bytes.length - value.length; i++) {
            for (int j = 0; j < value.length; j++) {
                if (bytes[i + j] != value[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
    private static AttachmentException invalid() {
        return new AttachmentException(AttachmentException.Reason.INVALID_FILE,
                "only valid JPEG, PNG, and PDF files are accepted");
    }
    private record DetectedType(String mime, String extension) { }
    public record StoredFile(String storageKey, String originalName, String mimeType, long sizeBytes, String sha256) { }
}
