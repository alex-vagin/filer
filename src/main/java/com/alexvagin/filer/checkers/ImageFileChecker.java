package com.alexvagin.filer.checkers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * EN: Validates image files (JPEG, PNG, TIFF) by verifying format headers, protecting against
 * decompression bombs (width/height/pixel limits), and strictly decoding pixel data via ImageIO.
 * <p>
 * RU: Проверяет изображения (JPEG, PNG, TIFF): проверяет заголовки формата, защищает от
 * decompression bomb (лимиты ширины/высоты/пикселей) и выполняет полное декодирование пикселей через ImageIO.
 */
public class ImageFileChecker extends FileChecker {

    private static final Logger LOG = LoggerFactory.getLogger(ImageFileChecker.class);

    public static final int DEFAULT_MAX_WIDTH = 20_000;
    public static final int DEFAULT_MAX_HEIGHT = 20_000;
    public static final long DEFAULT_MAX_PIXELS = 100_000_000L; // 100 MP
    private static final List<String> DEFAULT_EXTENSIONS = List.of("jpeg", "jpg", "png", "tiff", "tif");

    static {
        ImageIO.scanForPlugins();
    }

    private final int maxWidth;
    private final int maxHeight;
    private final long maxPixels;

    public ImageFileChecker() {
        this(DEFAULT_EXTENSIONS, DEFAULT_MAX_BYTES, DEFAULT_MAX_WIDTH, DEFAULT_MAX_HEIGHT, DEFAULT_MAX_PIXELS);
    }

    public ImageFileChecker(Collection<String> extensions, long maxBytes, int maxWidth, int maxHeight, long maxPixels) {
        super(extensions, maxBytes);
        if (maxWidth <= 0 || maxHeight <= 0 || maxPixels <= 0) {
            throw new IllegalArgumentException("Image dimension limits must be positive");
        }
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.maxPixels = maxPixels;
    }

    @Override
    public CheckResult check(final Path path) {
        ValidationDetails details = validate(path);
        return details.checkResult();
    }

    /**
     * EN: Validates an image and returns detailed metadata (normalized format, dimensions, and {@link CheckResult}).
     * RU: Проверяет изображение и возвращает детальные метаданные (нормализованный формат, размеры и {@link CheckResult}).
     */
    public ValidationDetails validate(final Path path) {
        CheckResult basicFailure = validateBasicPath(path);
        if (basicFailure != null) {
            return new ValidationDetails(basicFailure, "", 0, 0);
        }

        try (InputStream rawStream = Files.newInputStream(path);
             ImageInputStream in = ImageIO.createImageInputStream(rawStream)) {
            if (in == null) {
                LOG.error("Unable to open ImageInputStream for {}", path);
                return new ValidationDetails(
                        CheckResult.corrupted(name(), "Unable to open ImageInputStream"), "", 0, 0);
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                LOG.error("No ImageIO reader found (unsupported or not an image): {}", path);
                return new ValidationDetails(
                        CheckResult.corrupted(name(), "No ImageIO reader found (unsupported or corrupted image)"),
                        "", 0, 0);
            }

            ImageReader reader = readers.next();
            try {
                String rawFormat = safeLower(reader.getFormatName());
                String normalizedFormat = normalizeFormat(rawFormat);
                if (normalizedFormat == null || !supportedExtensions().contains(normalizedFormat)) {
                    LOG.error("Unsupported image format '{}' for {}", rawFormat, path);
                    return new ValidationDetails(
                            CheckResult.corrupted(name(), "Unsupported image format: " + rawFormat),
                            normalizedFormat == null ? "" : normalizedFormat, 0, 0);
                }

                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);

                if (width <= 0 || height <= 0) {
                    LOG.error("Invalid image dimensions ({}x{}) for {}", width, height, path);
                    return new ValidationDetails(
                            CheckResult.corrupted(name(), "Invalid image dimensions: " + width + "x" + height),
                            normalizedFormat, width, height);
                }
                if (width > maxWidth || height > maxHeight) {
                    LOG.error("Image dimensions ({}x{}) exceed limit ({}x{}) for {}",
                            width, height, maxWidth, maxHeight, path);
                    return new ValidationDetails(
                            CheckResult.corrupted(name(), "Image dimensions exceed limit: " + width + "x" + height),
                            normalizedFormat, width, height);
                }
                long pixels = (long) width * height;
                if (pixels > maxPixels) {
                    LOG.error("Too many pixels ({} > {}) in {}", pixels, maxPixels, path);
                    return new ValidationDetails(
                            CheckResult.corrupted(name(), "Too many pixels (possible decompression bomb): " + pixels),
                            normalizedFormat, width, height);
                }

                BufferedImage img = reader.read(0);
                if (img == null) {
                    LOG.error("Decoded image is null for {}", path);
                    return new ValidationDetails(
                            CheckResult.corrupted(name(), "Decoded image is null"),
                            normalizedFormat, width, height);
                }

                return new ValidationDetails(
                        CheckResult.valid(name()), normalizedFormat, img.getWidth(), img.getHeight());
            } finally {
                // EN: Always release native/ImageIO reader resources even on decode exceptions.
                // RU: Всегда освобождаем ресурсы ImageReader даже при ошибках декодирования.
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("Image decode failed for {}: {}", path, e.getMessage());
            return new ValidationDetails(
                    CheckResult.corrupted(name(), "Image decode failed: " + e.getMessage(), e), "", 0, 0);
        }
    }

    private static String normalizeFormat(String format) {
        if (format == null) {
            return null;
        }
        return switch (format) {
            case "jpg" -> "jpeg";
            case "tif" -> "tiff";
            default -> format;
        };
    }

    private static String safeLower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    /**
     * EN: Detailed image validation outcome.
     * RU: Детальный результат проверки изображения.
     */
    public record ValidationDetails(
            CheckResult checkResult,
            String format,
            int width,
            int height
    ) {
        public boolean ok() {
            return checkResult.isValid();
        }
    }
}
