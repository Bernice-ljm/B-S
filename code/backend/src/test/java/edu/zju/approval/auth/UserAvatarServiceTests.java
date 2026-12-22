package edu.zju.approval.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserAvatarServiceTests {
    @TempDir
    Path root;

    @Test
    void storesAndReadsAvatarForOnlyTheSpecifiedUser() {
        byte[] png = png();
        var stored = service().store(17L, file("avatar.png", "image/png", png));

        assertEquals("image/png", stored.mimeType());
        assertArrayEquals(png, service().find(17L).orElseThrow().bytes());
        assertTrue(service().find(18L).isEmpty());
    }

    @Test
    void replacingAvatarChangesVersionAndRemovesThePreviousFormat() {
        var service = service();
        long firstVersion = service.store(21L, file("avatar.png", "image/png", png())).version();
        long secondVersion = service.store(21L, file("avatar.jpg", "image/jpeg", jpeg())).version();

        var current = service.find(21L).orElseThrow();
        assertTrue(secondVersion > firstVersion);
        assertEquals("image/jpeg", current.mimeType());
        assertArrayEquals(jpeg(), current.bytes());
    }

    @Test
    void rejectsUnsupportedForgedAndOversizedFiles() {
        var service = service();
        assertReason(UserAvatarException.Reason.INVALID_FILE,
                () -> service.store(1L, file("avatar.pdf", "application/pdf", "%PDF".getBytes())));
        assertReason(UserAvatarException.Reason.INVALID_FILE,
                () -> service.store(1L, file("avatar.png", "image/png", jpeg())));
        assertReason(UserAvatarException.Reason.TOO_LARGE,
                () -> service.store(1L, file("avatar.png", "image/png",
                        new byte[(int) UserAvatarService.MAX_BYTES + 1])));
    }

    @Test
    void deleteRestoresTheNoAvatarState() {
        var service = service();
        service.store(9L, file("avatar.png", "image/png", png()));
        service.delete(9L);

        assertFalse(service.find(9L).isPresent());
        assertEquals(0L, service.version(9L));
    }

    private UserAvatarService service() {
        return new UserAvatarService(root.toString());
    }

    private static MockMultipartFile file(String name, String type, byte[] content) {
        return new MockMultipartFile("file", name, type, content);
    }

    private static byte[] jpeg() {
        return new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1, 2, (byte) 0xff, (byte) 0xd9};
    }

    private static byte[] png() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0,
                'I', 'E', 'N', 'D', (byte) 0xae, 0x42, 0x60, (byte) 0x82};
    }

    private static void assertReason(UserAvatarException.Reason reason, Runnable operation) {
        assertEquals(reason, assertThrows(UserAvatarException.class, operation::run).reason());
    }
}
