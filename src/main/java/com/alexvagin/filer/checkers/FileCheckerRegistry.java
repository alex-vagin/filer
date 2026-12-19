package com.alexvagin.filer.checkers;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * EN: Immutable registry mapping normalized file extensions to {@link FileChecker} instances.
 * <p>
 * RU: Неизменяемый реестр, сопоставляющий нормализованные расширения файлов с экземплярами {@link FileChecker}.
 */
public final class FileCheckerRegistry {

    private final Map<String, FileChecker> checkersByExtension;

    private FileCheckerRegistry(Map<String, FileChecker> checkersByExtension) {
        this.checkersByExtension = Collections.unmodifiableMap(new LinkedHashMap<>(checkersByExtension));
    }

    /**
     * EN: Returns an empty registry with no registered checkers.
     * RU: Возвращает пустой реестр без зарегистрированных чекеров.
     */
    public static FileCheckerRegistry empty() {
        return new FileCheckerRegistry(Map.of());
    }

    /**
     * EN: Returns a default registry containing {@link ZipFileChecker} and {@link ImageFileChecker}.
     * RU: Возвращает дефолтный реестр с {@link ZipFileChecker} и {@link ImageFileChecker}.
     */
    public static FileCheckerRegistry defaults() {
        return builder()
                .register(new ZipFileChecker())
                .register(new ImageFileChecker())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * EN: Finds a checker registered for the given file's extension.
     * RU: Ищет чекер, зарегистрированный для расширения указанного файла.
     */
    public Optional<FileChecker> findFor(Path path) {
        String ext = FileChecker.getFileExtension(path);
        if (ext.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(checkersByExtension.get(ext));
    }

    /**
     * EN: Returns an unmodifiable view of extension-to-checker mappings.
     * RU: Возвращает неизменяемую карту соответствий «расширение → чекер».
     */
    public Map<String, FileChecker> asMap() {
        return checkersByExtension;
    }

    public boolean isEmpty() {
        return checkersByExtension.isEmpty();
    }

    public static final class Builder {
        private final Map<String, FileChecker> map = new LinkedHashMap<>();

        /**
         * EN: Registers a checker for all of its {@link FileChecker#supportedExtensions()}.
         * RU: Регистрирует чекер для всех его поддерживаемых расширений.
         */
        public Builder register(FileChecker checker) {
            Objects.requireNonNull(checker, "checker must not be null");
            for (String ext : checker.supportedExtensions()) {
                map.put(FileChecker.normalizeExtension(ext), checker);
            }
            return this;
        }

        /**
         * EN: Registers a checker explicitly for one specific extension.
         * RU: Явно регистрирует чекер для одного конкретного расширения.
         */
        public Builder register(String extension, FileChecker checker) {
            Objects.requireNonNull(extension, "extension must not be null");
            Objects.requireNonNull(checker, "checker must not be null");
            map.put(FileChecker.normalizeExtension(extension), checker);
            return this;
        }

        public FileCheckerRegistry build() {
            return new FileCheckerRegistry(map);
        }
    }
}
