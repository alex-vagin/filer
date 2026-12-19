package com.alexvagin.filer;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * EN: Strategy for selecting the I/O {@code ByteBuffer} size used by {@code AsynchronousFileChannel}.
 * {@link #auto()} inspects both source and destination {@link FileStore#getBlockSize()}, computes a common
 * block-aligned unit (LCM / max), and scales smoothly with file size (up to 1 MiB for large files, capped at 4 MiB)
 * to balance minimal syscall overhead against memory footprint.
 * <p>
 * RU: Стратегия выбора размера I/O буфера {@code ByteBuffer} для {@code AsynchronousFileChannel}.
 * {@link #auto()} учитывает размер блока ФС источника и назначения ({@link FileStore#getBlockSize()}),
 * выравнивает размер по общему кратному (НОК / максимум) и масштабирует окно по размеру файла
 * (до 1 МиБ для крупных файлов, потолок 4 МиБ), минимизируя системные вызовы и расход памяти.
 */
public sealed interface BufferSizePolicy permits BufferSizePolicy.Auto, BufferSizePolicy.Fixed {

    int FALLBACK_BLOCK_SIZE = 4 * 1024;           // 4 KiB
    int MEDIUM_TARGET_BYTES = 256 * 1024;         // 256 KiB
    int LARGE_TARGET_BYTES = 1024 * 1024;         // 1 MiB
    long LARGE_FILE_THRESHOLD = 16L * 1024 * 1024; // 16 MiB
    int MAX_AUTO_BUFFER_BYTES = 4 * 1024 * 1024;  // 4 MiB

    /**
     * EN: Returns the default adaptive, filesystem-block-aligned buffer sizing policy.
     * RU: Возвращает дефолтную адаптивную политику с выравниванием по размеру блока ФС.
     */
    static BufferSizePolicy auto() {
        return Auto.INSTANCE;
    }

    /**
     * EN: Returns a fixed buffer size policy in bytes.
     * RU: Возвращает политику с фиксированным размером буфера в байтах.
     */
    static BufferSizePolicy fixed(int bytes) {
        return new Fixed(bytes);
    }

    /**
     * EN: Computes the buffer size in bytes for transferring {@code fileSize} bytes from {@code source} to {@code targetDir}.
     * RU: Вычисляет размер буфера в байтах для переноса {@code fileSize} байт из {@code source} в {@code targetDir}.
     */
    int resolveBufferSize(Path source, Path targetDir, long fileSize);

    /**
     * EN: Adaptive block-aligned buffer size policy.
     * RU: Адаптивная политика с выравниванием по блокам ФС источника и назначения.
     */
    record Auto() implements BufferSizePolicy {
        static final Auto INSTANCE = new Auto();

        @Override
        public int resolveBufferSize(Path source, Path targetDir, long fileSize) {
            long srcBlock = queryBlockSize(source);
            long dstBlock = queryBlockSize(targetDir);
            return computeAutoSize(srcBlock, dstBlock, fileSize);
        }

        /**
         * EN: Pure calculation helper (package-accessible for deterministic unit testing).
         * RU: Чистая функция расчёта размера буфера (удобна для детерминированных юнит-тестов).
         */
        public static int computeAutoSize(long srcBlockSize, long dstBlockSize, long fileSize) {
            long sb = normalizeBlockSize(srcBlockSize);
            long db = normalizeBlockSize(dstBlockSize);
            long align = computeAlignment(sb, db);

            long desiredTarget = fileSize >= LARGE_FILE_THRESHOLD ? LARGE_TARGET_BYTES : MEDIUM_TARGET_BYTES;
            long target = fileSize > 0 ? Math.min(desiredTarget, fileSize) : align;
            target = Math.max(target, align);

            // EN: Round up to an exact multiple of the alignment unit so both filesystems stay block-aligned.
            // RU: Округляем вверх до точного кратного единице выравнивания, чтобы соблюсти выравнивание обеих ФС.
            long rounded = ((target + align - 1) / align) * align;
            if (rounded > MAX_AUTO_BUFFER_BYTES) {
                long capped = (MAX_AUTO_BUFFER_BYTES / align) * align;
                rounded = capped > 0 ? capped : Math.min(align, MAX_AUTO_BUFFER_BYTES);
            }
            return (int) Math.max(FALLBACK_BLOCK_SIZE, rounded);
        }

        private static long normalizeBlockSize(long blockSize) {
            if (blockSize <= 0 || blockSize > MAX_AUTO_BUFFER_BYTES) {
                return FALLBACK_BLOCK_SIZE;
            }
            return blockSize;
        }

        private static long computeAlignment(long a, long b) {
            long gcd = gcd(a, b);
            long lcm = (a / gcd) * b;
            // EN: Guard against non-power-of-two oddities creating huge LCMs; fall back to max(a, b).
            // RU: Защита от слишком большого НОК для нестандартных размеров блоков; fallback на max(a, b).
            if (lcm <= 0 || lcm > MAX_AUTO_BUFFER_BYTES) {
                return Math.max(a, b);
            }
            return lcm;
        }

        private static long gcd(long a, long b) {
            while (b != 0) {
                long tmp = a % b;
                a = b;
                b = tmp;
            }
            return a;
        }

        private static long queryBlockSize(Path path) {
            if (path == null) {
                return FALLBACK_BLOCK_SIZE;
            }
            try {
                Path probe = Files.exists(path) ? path : path.getParent();
                if (probe != null && Files.exists(probe)) {
                    FileStore store = Files.getFileStore(probe);
                    long blockSize = store.getBlockSize();
                    if (blockSize > 0) {
                        return blockSize;
                    }
                }
            } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
                // EN: Some filesystems/providers do not expose block size; use safe 4 KiB fallback.
                // RU: Некоторые ФС не отдают размер блока; используем безопасный fallback 4 КиБ.
            }
            return FALLBACK_BLOCK_SIZE;
        }
    }

    /**
     * EN: Fixed buffer size policy.
     * RU: Политика с фиксированным размером буфера.
     */
    record Fixed(int bytes) implements BufferSizePolicy {
        public Fixed {
            if (bytes < 512) {
                throw new IllegalArgumentException("Fixed buffer size must be at least 512 bytes: " + bytes);
            }
        }

        @Override
        public int resolveBufferSize(Path source, Path targetDir, long fileSize) {
            return bytes;
        }
    }
}
