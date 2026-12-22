package edu.zju.approval.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class UserAvatarService {
    public static final long MAX_BYTES = 2L * 1024 * 1024;

    private final Path configuredRoot;

    public UserAvatarService(@Value("${app.storage.attachment-root}") String attachmentRoot) {
        this.configuredRoot = Path.of(attachmentRoot).toAbsolutePath().normalize().resolve("avatars");
    }

    public synchronized AvatarDescriptor store(long userId, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw invalidFile();
        }
        if (file.getSize() > MAX_BYTES) {
            throw new UserAvatarException(UserAvatarException.Reason.TOO_LARGE,
                    "Avatar exceeds the 2 MB limit");
        }

        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) {
                throw invalidFile();
            }
            if (bytes.length > MAX_BYTES) {
                throw new UserAvatarException(UserAvatarException.Reason.TOO_LARGE,
                        "Avatar exceeds the 2 MB limit");
            }

            DetectedImage image = detect(bytes);
            String extension = extension(file.getOriginalFilename());
            String declaredMime = file.getContentType();
            boolean extensionMatches = image != null && (image.extension().equals(extension)
                    || ("image/jpeg".equals(image.mimeType()) && ".jpeg".equals(extension)));
            if (image == null || declaredMime == null
                    || !image.mimeType().equalsIgnoreCase(declaredMime) || !extensionMatches) {
                throw invalidFile();
            }

            Path root = root();
            Path destination = avatarPath(root, userId, image.extension());
            long previousVersion = latestVersion(root, userId);
            Path temporary = root.resolve("." + userId + "-" + UUID.randomUUID() + ".upload.tmp");
            try {
                Files.write(temporary, bytes);
                moveReplacing(temporary, destination);
                Files.setLastModifiedTime(destination, FileTime.fromMillis(
                        Math.max(System.currentTimeMillis(), previousVersion + 1)));
            } finally {
                Files.deleteIfExists(temporary);
            }
            deleteOtherFormat(root, userId, image.extension());
            return descriptor(destination, image.mimeType());
        } catch (UserAvatarException exception) {
            throw exception;
        } catch (IOException exception) {
            throw storageFailure(exception);
        }
    }

    public synchronized Optional<AvatarDescriptor> find(long userId) {
        try {
            Path root = root();
            return candidates(root, userId)
                    .filter(Files::isRegularFile)
                    .max(Comparator.comparingLong(this::lastModified))
                    .map(path -> descriptor(path, mimeType(path)));
        } catch (IOException exception) {
            throw storageFailure(exception);
        }
    }

    public long version(long userId) {
        try {
            return latestVersion(root(), userId);
        } catch (IOException exception) {
            throw storageFailure(exception);
        }
    }

    public synchronized void delete(long userId) {
        try {
            Path root = root();
            for (Path path : candidates(root, userId).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException exception) {
            throw storageFailure(exception);
        }
    }

    private Path root() throws IOException {
        Files.createDirectories(configuredRoot);
        return configuredRoot.toRealPath();
    }

    private static Stream<Path> candidates(Path root, long userId) {
        return Stream.of(avatarPath(root, userId, ".jpg"), avatarPath(root, userId, ".png"));
    }

    private static Path avatarPath(Path root, long userId, String extension) {
        if (userId <= 0 || !(".jpg".equals(extension) || ".png".equals(extension))) {
            throw new IllegalArgumentException("Invalid avatar path");
        }
        Path path = root.resolve("user-" + userId + extension).normalize();
        if (!root.equals(path.getParent())) {
            throw new IllegalArgumentException("Avatar path escaped its root");
        }
        return path;
    }

    private static void deleteOtherFormat(Path root, long userId, String retainedExtension) throws IOException {
        String otherExtension = ".jpg".equals(retainedExtension) ? ".png" : ".jpg";
        Files.deleteIfExists(avatarPath(root, userId, otherExtension));
    }

    private static void moveReplacing(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private AvatarDescriptor descriptor(Path path, String mimeType) {
        try {
            return new AvatarDescriptor(Files.readAllBytes(path), mimeType, Files.getLastModifiedTime(path).toMillis());
        } catch (IOException exception) {
            throw storageFailure(exception);
        }
    }

    private long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException exception) {
            return Long.MIN_VALUE;
        }
    }

    private long latestVersion(Path root, long userId) {
        return candidates(root, userId)
                .filter(Files::isRegularFile)
                .mapToLong(this::lastModified)
                .max()
                .orElse(0L);
    }

    private static String mimeType(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")
                ? "image/png" : "image/jpeg";
    }

    private static String extension(String name) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static DetectedImage detect(byte[] bytes) {
        if (starts(bytes, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff})
                && bytes.length >= 2 && bytes[bytes.length - 2] == (byte) 0xff
                && bytes[bytes.length - 1] == (byte) 0xd9) {
            return new DetectedImage("image/jpeg", ".jpg");
        }
        byte[] pngEnd = new byte[]{0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xae, 0x42, 0x60, (byte) 0x82};
        if (starts(bytes, new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}) && ends(bytes, pngEnd)) {
            return new DetectedImage("image/png", ".png");
        }
        return null;
    }

    private static boolean starts(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (bytes[index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    private static boolean ends(byte[] bytes, byte[] suffix) {
        if (bytes.length < suffix.length) {
            return false;
        }
        for (int index = 0; index < suffix.length; index++) {
            if (bytes[bytes.length - suffix.length + index] != suffix[index]) {
                return false;
            }
        }
        return true;
    }

    private static UserAvatarException invalidFile() {
        return new UserAvatarException(UserAvatarException.Reason.INVALID_FILE,
                "Only valid JPEG and PNG avatars are accepted");
    }

    private static UserAvatarException storageFailure(IOException cause) {
        return new UserAvatarException(UserAvatarException.Reason.STORAGE_UNAVAILABLE,
                "Avatar storage is unavailable", cause);
    }

    private record DetectedImage(String mimeType, String extension) {
    }

    public record AvatarDescriptor(byte[] bytes, String mimeType, long version) {
    }
}
