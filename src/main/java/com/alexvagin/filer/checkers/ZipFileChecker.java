package com.alexvagin.filer.checkers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * EN: Validates ZIP archive integrity by streaming all entries and verifying every entry's CRC32 checksum.
 * Rejects non-ZIP or empty-header files that contain zero valid ZIP entries.
 * <p>
 * RU: Проверяет целостность ZIP-архива потоковым чтением всех записей и сверкой CRC32 каждой записи.
 * Отклоняет не-ZIP файлы и файлы без валидных ZIP-записей.
 */
public class ZipFileChecker extends FileChecker {

    private static final Logger LOG = LoggerFactory.getLogger(ZipFileChecker.class);
    private static final int READ_BUFFER_SIZE = 64 * 1024;
    private static final List<String> DEFAULT_EXTENSIONS = List.of("zip");

    public ZipFileChecker() {
        this(DEFAULT_EXTENSIONS, DEFAULT_MAX_BYTES);
    }

    public ZipFileChecker(Collection<String> extensions, long maxBytes) {
        super(extensions, maxBytes);
    }

    @Override
    public CheckResult check(final Path zipFile) {
        CheckResult basicFailure = validateBasicPath(zipFile);
        if (basicFailure != null) {
            return basicFailure;
        }
        try (InputStream in = new BufferedInputStream(Files.newInputStream(zipFile), READ_BUFFER_SIZE)) {
            return check(in);
        } catch (IOException e) {
            LOG.error("Unable to open ZIP file {}", zipFile, e);
            return CheckResult.executionError(name(), "Unable to open ZIP file: " + e.getMessage(), e);
        }
    }

    /**
     * EN: Validates a ZIP stream by reading every entry and comparing computed CRC32 with header CRC32.
     * RU: Проверяет ZIP-поток, считывая каждую запись и сравнивая вычисленный CRC32 с заголовком.
     */
    public CheckResult check(final InputStream inputStream) {
        if (inputStream == null) {
            return CheckResult.corrupted(name(), "InputStream is null");
        }
        try (ZipInputStream zis = new ZipInputStream(inputStream)) {
            byte[] buffer = new byte[READ_BUFFER_SIZE];
            int entryCount = 0;
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (!entry.isDirectory()) {
                    CRC32 crc = new CRC32();
                    int len;
                    while ((len = zis.read(buffer)) > 0) {
                        crc.update(buffer, 0, len);
                    }
                    long expectedCrc = entry.getCrc();
                    if (expectedCrc != -1L && expectedCrc != crc.getValue()) {
                        LOG.error("ZIP entry '{}' has invalid CRC32 (expected={}, actual={})",
                                entry.getName(), expectedCrc, crc.getValue());
                        zis.closeEntry();
                        return CheckResult.corrupted(name(),
                                "Invalid CRC32 for ZIP entry '" + entry.getName() + "'");
                    }
                }
                zis.closeEntry();
            }
            if (entryCount == 0) {
                // EN: ZipInputStream returns null immediately for non-ZIP or empty archives.
                // RU: ZipInputStream сразу возвращает null для не-ZIP файлов или пустых архивов.
                return CheckResult.corrupted(name(), "Not a valid ZIP archive or archive contains no entries");
            }
            return CheckResult.valid(name());
        } catch (ZipException | IllegalArgumentException e) {
            LOG.error("Corrupted ZIP stream", e);
            return CheckResult.corrupted(name(), "Corrupted ZIP archive: " + e.getMessage(), e);
        } catch (IOException e) {
            LOG.error("I/O error while reading ZIP stream", e);
            return CheckResult.corrupted(name(), "Unable to read ZIP archive: " + e.getMessage(), e);
        }
    }

    /**
     * EN: Convenience boolean check for an {@link InputStream}.
     * RU: Удобная булева проверка для {@link InputStream}.
     */
    public boolean test(final InputStream inputStream) {
        return check(inputStream).isValid();
    }
}
