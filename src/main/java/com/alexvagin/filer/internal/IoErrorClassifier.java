package com.alexvagin.filer.internal;

import com.alexvagin.filer.error.FileError;
import com.alexvagin.filer.error.FileTransferError;
import com.alexvagin.filer.error.InsufficientDiskSpaceError;
import com.alexvagin.filer.error.InvalidTargetNameError;
import com.alexvagin.filer.error.PathTooLongError;
import com.alexvagin.filer.error.SourceAccessDeniedError;
import com.alexvagin.filer.error.SourceLockedError;
import com.alexvagin.filer.error.SourceNotFoundError;
import com.alexvagin.filer.error.TargetAlreadyExistsError;
import com.alexvagin.filer.error.TargetDirectoryMissingError;
import com.alexvagin.filer.error.TargetFileSizeLimitError;
import com.alexvagin.filer.error.TargetIsDirectoryError;
import com.alexvagin.filer.error.TargetLockedError;
import com.alexvagin.filer.error.TargetNotWritableError;
import com.alexvagin.filer.error.TargetReadOnlyError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributes;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * EN: Classifies low-level {@link IOException} instances and OS path constraints into specific
 * {@link FileError} subclasses so targeted user and prebuilt handlers trigger accurately even on TOCTOU races.
 * <p>
 * RU: Классифицирует низкоуровневые {@link IOException} и ограничения ОС в конкретные подклассы
 * {@link FileError}, чтобы целевые пользовательские и prebuilt-обработчики срабатывали даже при гонках TOCTOU.
 */
public final class IoErrorClassifier {

    private static final boolean IS_WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final int MAX_FILENAME_BYTES = 255;
    private static final int WINDOWS_SOFT_MAX_PATH = 260;
    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private IoErrorClassifier() {
    }

    /**
     * EN: Checks whether a file currently has a read-only attribute (Windows DOS attribute or non-writable POSIX file).
     * RU: Проверяет, установлен ли у файла атрибут read-only (Windows DOS или отсутствие права записи POSIX).
     */
    public static boolean isReadOnly(Path path) {
        if (path == null || !Files.exists(path)) {
            return false;
        }
        try {
            DosFileAttributes dos = Files.readAttributes(path, DosFileAttributes.class);
            if (dos.isReadOnly()) {
                return true;
            }
        } catch (UnsupportedOperationException | IOException ignored) {
            // EN: Non-DOS filesystem; check Files.isWritable below. / RU: Не-DOS ФС; проверяем Files.isWritable ниже.
        }
        return !Files.isWritable(path);
    }

    /**
     * EN: Validates target filename and path length constraints before touching the destination directory.
     * Returns {@code null} if valid, or a {@link PathTooLongError} / {@link InvalidTargetNameError}.
     * <p>
     * RU: Проверяет корректность имени и длины целевого пути до обращения к целевому каталогу.
     * Возвращает {@code null}, если путь корректен, иначе {@link PathTooLongError} или {@link InvalidTargetNameError}.
     */
    public static FileError validateTargetPath(Path source, Path target, boolean strictWindowsPathLength) {
        if (target == null || target.getFileName() == null) {
            return new InvalidTargetNameError(source, target, "", "Target path has no file name", null);
        }
        String fileName = target.getFileName().toString();
        int nameBytes = fileName.getBytes(StandardCharsets.UTF_8).length;
        if (nameBytes > MAX_FILENAME_BYTES) {
            return new PathTooLongError(source, target, nameBytes, MAX_FILENAME_BYTES,
                    "Target file name exceeds 255 UTF-8 bytes (" + nameBytes + " bytes)", null);
        }
        if (IS_WINDOWS) {
            if (hasIllegalWindowsFileName(fileName)) {
                return new InvalidTargetNameError(source, target, fileName,
                        "Target file name is invalid on Windows: '" + fileName + "'", null);
            }
            if (strictWindowsPathLength) {
                String fullPath = target.toAbsolutePath().normalize().toString();
                if (!fullPath.startsWith("\\\\?\\") && fullPath.length() >= WINDOWS_SOFT_MAX_PATH) {
                    return new PathTooLongError(source, target, fullPath.length(), WINDOWS_SOFT_MAX_PATH,
                            "Target path exceeds Windows MAX_PATH (" + fullPath.length() + " chars)", null);
                }
            }
        } else if (fileName.indexOf('\0') >= 0) {
            return new InvalidTargetNameError(source, target, fileName,
                    "Target file name contains null character", null);
        }
        return null;
    }

    static boolean hasIllegalWindowsFileName(String fileName) {
        if (fileName.isEmpty() || fileName.endsWith(" ") || fileName.endsWith(".")) {
            return true;
        }
        for (int i = 0; i < fileName.length(); i++) {
            char c = fileName.charAt(i);
            if (c < 0x20 || c == '<' || c == '>' || c == ':' || c == '"' || c == '/' || c == '\\' || c == '|' || c == '?' || c == '*') {
                return true;
            }
        }
        int dot = fileName.indexOf('.');
        String stem = (dot >= 0 ? fileName.substring(0, dot) : fileName).toUpperCase(Locale.ROOT);
        return WINDOWS_RESERVED_NAMES.contains(stem);
    }

    /**
     * EN: Classifies an {@link IOException} thrown while opening/probing the source file.
     * RU: Классифицирует {@link IOException}, возникшее при открытии/проверке исходного файла.
     */
    public static FileError classifySourceAccessError(Path source, Path target, IOException e) {
        if (e instanceof NoSuchFileException) {
            return new SourceNotFoundError(source, target, "Source file disappeared: " + e.getMessage());
        }
        if (isLockException(e)) {
            return new SourceLockedError(source, target, "Source file is locked by another process: " + e.getMessage(), e);
        }
        return new SourceAccessDeniedError(source, target, "Cannot read source file: " + e.getMessage(), e);
    }

    /**
     * EN: Classifies an {@link IOException} thrown during transfer, move, or commit.
     * RU: Классифицирует {@link IOException}, возникшее при копировании, перемещении или фиксации результата.
     */
    public static FileError classifyTransferError(
            Path source,
            Path target,
            long sourceSize,
            IOException e
    ) {
        String msg = safeLower(e.getMessage());
        if (e instanceof NoSuchFileException) {
            if (source != null && !Files.exists(source)) {
                return new SourceNotFoundError(source, target, "Source file no longer exists: " + e.getMessage());
            }
            Path parent = target != null ? target.getParent() : null;
            if (parent != null && !Files.exists(parent)) {
                return new TargetDirectoryMissingError(source, target, parent,
                        "Target parent directory does not exist: " + parent);
            }
        }
        if (e instanceof FileAlreadyExistsException) {
            return buildTargetAlreadyExists(source, target, sourceSize);
        }
        if (e instanceof DirectoryNotEmptyException || (target != null && Files.isDirectory(target))) {
            return new TargetIsDirectoryError(source, target, "Target exists as a directory: " + target);
        }
        if (isDiskFullMessage(msg)) {
            long usable = queryUsableSpace(target);
            return new InsufficientDiskSpaceError(source, target, sourceSize, usable,
                    "Insufficient disk space during transfer: " + e.getMessage(), e);
        }
        if (isFileTooLargeForFsMessage(msg)) {
            return new TargetFileSizeLimitError(source, target, sourceSize,
                    "File exceeds target filesystem size limit: " + e.getMessage(), e);
        }
        if (isPathTooLongMessage(msg)) {
            int len = target != null ? target.toString().length() : 0;
            return new PathTooLongError(source, target, len, MAX_FILENAME_BYTES,
                    "Target path or filename is too long: " + e.getMessage(), e);
        }
        if (isInvalidNameMessage(msg)) {
            String fn = target != null && target.getFileName() != null ? target.getFileName().toString() : "";
            return new InvalidTargetNameError(source, target, fn,
                    "Target filename is invalid: " + e.getMessage(), e);
        }
        if (isLockException(e)) {
            if (target != null && Files.exists(target)) {
                return new TargetLockedError(source, target, "Target file is locked: " + e.getMessage(), e);
            }
            return new SourceLockedError(source, target, "Source file is locked: " + e.getMessage(), e);
        }
        if (e instanceof AccessDeniedException) {
            if (target != null && Files.exists(target) && isReadOnly(target)) {
                return new TargetReadOnlyError(source, target, "Target file is read-only: " + target, e);
            }
            Path parent = target != null ? target.getParent() : null;
            if (parent != null && Files.exists(parent) && !Files.isWritable(parent)) {
                return new TargetNotWritableError(source, target, parent,
                        "Target directory is not writable: " + parent, e);
            }
        }
        return new FileTransferError(source, target, "I/O error during file transfer: " + e.getMessage(), e);
    }

    public static TargetAlreadyExistsError buildTargetAlreadyExists(Path source, Path target, long sourceSize) {
        long targetSize = -1L;
        Instant srcMod = null;
        Instant dstMod = null;
        try {
            if (source != null && Files.exists(source)) {
                srcMod = Files.getLastModifiedTime(source).toInstant();
            }
            if (target != null && Files.exists(target)) {
                targetSize = Files.size(target);
                dstMod = Files.getLastModifiedTime(target).toInstant();
            }
        } catch (IOException ignored) {
            // EN: Best-effort metadata collection. / RU: Сбор метаданных в режиме best-effort.
        }
        return new TargetAlreadyExistsError(
                source, target, sourceSize, targetSize, srcMod, dstMod,
                "Target file already exists: " + target);
    }

    private static boolean isLockException(Throwable e) {
        String msg = safeLower(e.getMessage());
        return msg.contains("being used by another process")
                || msg.contains("sharing violation")
                || msg.contains("lock violation")
                || msg.contains("process cannot access")
                || msg.contains("text file busy");
    }

    private static boolean isDiskFullMessage(String msg) {
        return msg.contains("no space left")
                || msg.contains("not enough space")
                || msg.contains("disk full")
                || msg.contains("insufficient disk space")
                || msg.contains("there is not enough space on the disk")
                || msg.contains("enospc");
    }

    private static boolean isFileTooLargeForFsMessage(String msg) {
        return msg.contains("file too large")
                || msg.contains("efbig")
                || msg.contains("maximum file size");
    }

    private static boolean isPathTooLongMessage(String msg) {
        return msg.contains("name too long")
                || msg.contains("path too long")
                || msg.contains("enametoolong")
                || msg.contains("extension is too long");
    }

    private static boolean isInvalidNameMessage(String msg) {
        return msg.contains("filename, directory name, or volume label syntax is incorrect")
                || msg.contains("illegal char")
                || msg.contains("invalid argument");
    }

    private static long queryUsableSpace(Path target) {
        if (target == null) {
            return -1L;
        }
        try {
            Path parent = target.getParent();
            if (parent != null && Files.exists(parent)) {
                return Files.getFileStore(parent).getUsableSpace();
            }
        } catch (IOException ignored) {
            // Ignore
        }
        return -1L;
    }

    private static String safeLower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
