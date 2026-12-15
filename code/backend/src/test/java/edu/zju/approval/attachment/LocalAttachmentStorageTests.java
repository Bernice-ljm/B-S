package edu.zju.approval.attachment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class LocalAttachmentStorageTests {
    @TempDir Path root;

    @Test void storesValidPdfWithGeneratedKeyAndExactBytes() throws Exception {
        byte[] bytes = "%PDF-1.7\ncourse attachment\n%%EOF\n".getBytes();
        var stored = storage().store(file("quote.pdf", "application/pdf", bytes));
        assertNotEquals("quote.pdf", stored.storageKey());
        assertArrayEquals(bytes, Files.readAllBytes(storage().path(stored.storageKey())));
        assertEquals(64, stored.sha256().length());
    }

    @Test void rejectsEmptyAndOversizedFiles() {
        assertThrows(AttachmentException.class, () -> storage().store(file("empty.pdf", "application/pdf", new byte[0])));
        byte[] tooLarge = new byte[(int) LocalAttachmentStorage.MAX_BYTES + 1];
        assertEquals(AttachmentException.Reason.TOO_LARGE, assertThrows(AttachmentException.class,
                () -> storage().store(file("large.pdf", "application/pdf", tooLarge))).reason());
    }

    @Test void rejectsExtensionMimeAndContentMismatch() {
        byte[] pdf = "%PDF-1.7\n%%EOF".getBytes();
        assertThrows(AttachmentException.class, () -> storage().store(file("quote.png", "image/png", pdf)));
        assertThrows(AttachmentException.class, () -> storage().store(file("quote.pdf", "image/png", pdf)));
        assertThrows(AttachmentException.class, () -> storage().store(file("quote.pdf", "application/pdf", "not pdf".getBytes())));
    }

    @Test void rejectsTraversalFilenameAndGeneratedKeyEscape() {
        byte[] pdf = "%PDF-1.7\n%%EOF".getBytes();
        assertThrows(AttachmentException.class, () -> storage().store(file("../quote.pdf", "application/pdf", pdf)));
        assertThrows(java.io.IOException.class, () -> storage().path("../quote.pdf"));
        assertThrows(java.io.IOException.class, () -> storage().path("C:\\quote.pdf"));
    }

    @Test void sameOriginalNameNeverOverwrites() throws Exception {
        byte[] first = "%PDF-1.7\nfirst\n%%EOF".getBytes();
        byte[] second = "%PDF-1.7\nsecond\n%%EOF".getBytes();
        var one = storage().store(file("quote.pdf", "application/pdf", first));
        var two = storage().store(file("quote.pdf", "application/pdf", second));
        assertNotEquals(one.storageKey(), two.storageKey());
        assertArrayEquals(first, Files.readAllBytes(storage().path(one.storageKey())));
        assertArrayEquals(second, Files.readAllBytes(storage().path(two.storageKey())));
    }

    @Test void copyCreatesIndependentPhysicalFile() throws Exception {
        byte[] bytes = "%PDF-1.7\ncopy\n%%EOF".getBytes();
        var original = storage().store(file("quote.pdf", "application/pdf", bytes));
        String copied = storage().copy(original.storageKey(), original.sizeBytes(), original.sha256());
        assertNotEquals(original.storageKey(), copied);
        storage().delete(original.storageKey());
        assertArrayEquals(bytes, Files.readAllBytes(storage().path(copied)));
    }

    @Test void acceptsCompleteJpegAndPngSignatures() throws Exception {
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1, 2, (byte) 0xff, (byte) 0xd9};
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0,
                'I', 'E', 'N', 'D', (byte) 0xae, 0x42, 0x60, (byte) 0x82};
        assertTrue(storage().store(file("photo.jpeg", "image/jpeg", jpeg)).storageKey().endsWith(".jpg"));
        assertTrue(storage().store(file("receipt.png", "image/png", png)).storageKey().endsWith(".png"));
    }

    private LocalAttachmentStorage storage() { return new LocalAttachmentStorage(root); }
    private static MockMultipartFile file(String name, String mime, byte[] bytes) {
        return new MockMultipartFile("file", name, mime, Arrays.copyOf(bytes, bytes.length));
    }
}
