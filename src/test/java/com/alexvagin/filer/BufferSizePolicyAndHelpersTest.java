package com.alexvagin.filer;

import com.alexvagin.filer.checkers.CheckResult;
import com.alexvagin.filer.checkers.ImageFileChecker;
import com.alexvagin.filer.checkers.ZipFileChecker;
import com.alexvagin.filer.handler.Handlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EN: Unit tests for {@link BufferSizePolicy}, filename sanitization/truncation helpers, and content checkers.
 * RU: Юнит-тесты для {@link BufferSizePolicy}, санитизации/обрезки имён и чекеров содержимого.
 */
class BufferSizePolicyAndHelpersTest {

    @Test
    void autoBufferSizeAlignsToBothFilesystemsAndScalesWithFileSize() {
        // Small 10 KiB file on 4 KiB NTFS -> 12 KiB (3 * 4 KiB)
        assertEquals(12 * 1024, BufferSizePolicy.Auto.computeAutoSize(4096, 4096, 10_000));

        // Medium 5 MiB file on 4 KiB NTFS -> 256 KiB
        assertEquals(256 * 1024, BufferSizePolicy.Auto.computeAutoSize(4096, 4096, 5L * 1024 * 1024));

        // Large 50 MiB file from 4 KiB NTFS to 128 KiB ZFS/NAS -> 1 MiB (multiple of both 4 KiB and 128 KiB)
        int largeBuf = BufferSizePolicy.Auto.computeAutoSize(4096, 131_072, 50L * 1024 * 1024);
        assertEquals(1024 * 1024, largeBuf);
        assertEquals(0, largeBuf % 4096);
        assertEquals(0, largeBuf % 131_072);

        // 0-byte file -> alignment minimum (4 KiB)
        assertEquals(4096, BufferSizePolicy.Auto.computeAutoSize(4096, 4096, 0));

        // Invalid/unsupported block sizes -> fallback to 4 KiB alignment
        assertEquals(256 * 1024, BufferSizePolicy.Auto.computeAutoSize(-1, 0, 2L * 1024 * 1024));
    }

    @Test
    void sanitizeFileNameRemovesIllegalCharsAndReservedNames() {
        assertEquals("my_file_2026_.txt", Handlers.sanitizeFileName("my:file*2026?.txt"));
        assertEquals("_CON.txt", Handlers.sanitizeFileName("CON.txt"));
        assertEquals("_nul", Handlers.sanitizeFileName("nul"));
        assertEquals("trailing", Handlers.sanitizeFileName("trailing...   "));
        assertEquals("_unnamed", Handlers.sanitizeFileName("   "));
    }

    @Test
    void truncateUtf8FileNamePreservesExtensionAndUtf8Boundaries() {
        // Cyrillic characters take 2 bytes each in UTF-8
        String longCyrillic = "ОченьДлинноеИмяФайлаДляПроверкиОбрезкиПоГраницамЮникода.jpeg";
        String truncated = Handlers.truncateUtf8FileName(longCyrillic, 32);
        assertTrue(truncated.endsWith(".jpeg"));
        assertTrue(truncated.getBytes(StandardCharsets.UTF_8).length <= 32);
    }

    @Test
    void zipFileCheckerRejectsNonZipFakeArchive(@TempDir Path tempDir) throws IOException {
        Path fakeZip = tempDir.resolve("fake.zip");
        Files.writeString(fakeZip, "This is plain text, not a ZIP archive!");

        ZipFileChecker checker = new ZipFileChecker();
        CheckResult res = checker.check(fakeZip);
        assertTrue(res.isCorrupted());
        assertFalse(checker.test(fakeZip));
    }

    @Test
    void imageFileCheckerValidatesRealPngAndRejectsCorruptedPng(@TempDir Path tempDir) throws IOException {
        Path validPng = tempDir.resolve("ok.png");
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(img, "png", validPng.toFile());

        Path corruptedPng = tempDir.resolve("broken.png");
        Files.write(corruptedPng, new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3});

        ImageFileChecker checker = new ImageFileChecker();
        ImageFileChecker.ValidationDetails okDetails = checker.validate(validPng);
        assertTrue(okDetails.ok());
        assertEquals("png", okDetails.format());
        assertEquals(16, okDetails.width());
        assertEquals(16, okDetails.height());

        assertTrue(checker.check(corruptedPng).isCorrupted());
    }
}
