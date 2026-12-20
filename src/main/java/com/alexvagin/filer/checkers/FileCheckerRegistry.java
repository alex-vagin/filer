package com.alexvagin.filer.checkers;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable registry mapping normalized file extensions to {@link FileChecker} instances.
 */
public final class FileCheckerRegistry {

    private final Map<String, FileChecker> checkersByExtension;

    private FileCheckerRegistry(Map<String, FileChecker> checkersByExtension) {
        this.checkersByExtension = Collections.unmodifiableMap(new LinkedHashMap<>(checkersByExtension));
    }

    /**
     * Returns an empty registry with no registered checkers.
     */
    public static FileCheckerRegistry empty() {
        return new FileCheckerRegistry(Map.of());
    }

    /**
     * Returns a default registry containing {@link ZipFileChecker} and {@link ImageFileChecker}.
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
     * Finds a checker registered for the given file's extension.
     */
    public Optional<FileChecker> findFor(Path path) {
        String ext = FileChecker.getFileExtension(path);
        if (ext.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(checkersByExtension.get(ext));
    }

    /**
     * Returns an unmodifiable view of extension-to-checker mappings.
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
         * Registers a checker for all of its {@link FileChecker#supportedExtensions()}.
         */
        public Builder register(FileChecker checker) {
            Objects.requireNonNull(checker, "checker must not be null");
            for (String ext : checker.supportedExtensions()) {
                map.put(FileChecker.normalizeExtension(ext), checker);
            }
            return this;
        }

        /**
         * Registers a checker explicitly for one specific extension.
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
