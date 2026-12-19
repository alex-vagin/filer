# Filer

Non-blocking Java 21 library for reliable single-file copying, moving, content validation, and extensible error handling with built-in backpressure.

> **Language:** [English](#overview) | [Русский](#обзор-ru)

---

## Overview

`Filer` is designed for real-world file operations where many things can go wrong: read-only files, locked files, corrupted archives/images/videos, missing parent directories, existing targets, insufficient disk space, invalid target names, or mid-transfer I/O interruptions.

### Key Features

- **Pure Java 21, minimal dependencies** — no Lombok, no Apache Commons; uses standard `java.nio.file`, `AsynchronousFileChannel`, and Virtual Threads.
- **Non-blocking & reactive** — `copy(...)` and `move(...)` return `CompletableFuture<OperationResult>` immediately without blocking the caller thread.
- **Built-in backpressure** — limits concurrent file operations (`maxConcurrency = 5` by default) with a bounded pending queue (`maxPendingOperations = 1024`) and configurable `BackpressureStrategy` (`BLOCK_CALLER` by default, plus `REJECT` and `UNBOUNDED`).
- **Auto block-aligned I/O buffer** — `BufferSizePolicy.auto()` aligns direct `ByteBuffer` sizes to both source and destination filesystem block sizes (`FileStore.getBlockSize()`), scaling with file size for high throughput without wasting memory.
- **Typed error hierarchy & custom/prebuilt handlers** — every error condition is a typed `FileError` (with `CustomFileError` for user-defined errors). Register custom handlers per error class or category, or compose prebuilt `Handlers`.
- **Safe atomic commit** — cross-filesystem moves and copies write to a temporary `.filer-<id>.tmp` file, optionally verify byte-for-byte, preserve attributes, rename atomically, and only then remove the source.
- **Single-file focus** — `Filer` operates on a single file per call; directory traversal is left to the caller (see integration tests for examples).

---

## Requirements

- Java 21 or later

## Installation

### Maven

```xml
<dependency>
    <groupId>com.alexvagin</groupId>
    <artifactId>filer</artifactId>
    <version>0.1.0</version>
</dependency>
```

---

## Quick Start

### Default configuration

`Filer.builder().build()` produces a fully functional instance with sensible defaults for every option:

```java
try (Filer filer = Filer.builder().build()) {
    OperationResult result = filer.move(Path.of("inbox/photo.jpg"), Path.of("archive")).join();
    System.out.println(result.status()); // MOVED
}
```

### Advanced configuration

```java
try (Filer filer = Filer.builder()
        .sourceBaseDir(Path.of("D:/Inbox"))
        .destinationBaseDir(Path.of("D:/Archive"))
        .maxConcurrency(5)
        .maxPendingOperations(1024)
        .backpressureStrategy(BackpressureStrategy.BLOCK_CALLER)
        .bufferSizePolicy(BufferSizePolicy.auto())
        .verifyAfterCopy(true)
        .deleteIfNameMatchesGlob("*.tmp", "Thumbs.db", ".DS_Store")
        .skipIfNameMatchesGlob("*.part", "*.crdownload")
        .checkContent(true)
        .registerChecker(new ZipFileChecker())
        .registerChecker(new ImageFileChecker())
        .onError(SourceReadOnlyError.class, Handlers.clearReadOnlyAndRetry())
        .onError(TargetDirectoryMissingError.class, Handlers.createDirectoriesAndRetry())
        .onError(TargetAlreadyExistsError.class,
                Handlers.deleteSourceIfDuplicate()
                        .orElse(Handlers.renameWithNumericSuffix()))
        .onError(CorruptedFileError.class, Handlers.moveToQuarantine(Path.of("D:/Quarantine")))
        .onError(InsufficientDiskSpaceError.class, Handlers.redirectTo(Path.of("E:/Overflow")))
        .onError(FileError.class, Handlers.failFast())
        .build()) {

    CompletableFuture<OperationResult> future = filer.move(Path.of("2026/photo.jpg"));
    OperationResult result = future.join();
}
```

---

## Processing Pipeline

![Filer Pipeline Flowchart](.github/assets/flow-pipeline-en.svg)

---

## Error Handling Model

![Error Handling Flowchart](.github/assets/flow-error-handling-en.svg)

### Error Classes & Prebuilt Handlers

| Category | Error Class | When It Occurs | Prebuilt Handlers (`Handlers.*`) |
| :--- | :--- | :--- | :--- |
| **Arguments** | `NullArgumentError` | `source == null` or `destination == null` | `failFast`, `logAndSkip` |
| | `SameFileError` | `source` and `target` refer to the same file (excluding case-only rename) | `skip`, `failFast` |
| | `BackpressureRejectedError` | Pending queue full while `BackpressureStrategy.REJECT` is active | `failFast`, `logAndSkip` |
| **Source** | `SourceNotFoundError` | Source path does not exist | `logAndSkip`, `failFast` |
| | `SourceNotRegularFileError` | Source is a directory or special file | `logAndSkip`, `failFast` |
| | `SymlinkError` / `BrokenSymlinkError` | Source is a symlink (`SymlinkPolicy.ERROR`) or broken symlink | `logAndSkip`, `deleteSource`, `failFast` |
| | `SourceAccessDeniedError` | Missing OS read/delete permissions on source | `logAndSkip`, `failFast` |
| | `SourceLockedError` | Source is locked by another process (e.g. Windows sharing violation) | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `SourceReadOnlyError` | Source is read-only during `MOVE` | `clearReadOnlyAndRetry`, `copyInsteadOfMove`, `logAndSkip`, `failFast` |
| | `EmptySourceFileError` | Source file size is `0` bytes | `deleteSource`, `moveToQuarantine`, `allowProceed`, `logAndSkip`, `failFast` |
| | `SourceTooLargeError` | Source size exceeds configured `maxFileSize` | `logAndSkip`, `moveToQuarantine`, `failFast` |
| | `SourceDeleteError` | Failed to delete source matched by a delete pattern | `clearReadOnlyAndRetry`, `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| **Validation** | `UnsupportedExtensionError` | Content validation enabled, but no `FileChecker` matches extension | `allowProceed`, `logAndSkip`, `moveToQuarantine`, `deleteSource`, `failFast` |
| | `CorruptedFileError` | Registered `FileChecker` determined the file is corrupted | `moveToQuarantine`, `deleteSource`, `logAndSkip`, `failFast` |
| | `CheckerExecutionError` | Technical failure while running a checker (e.g. missing `ffmpeg`) | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| **Target** | `PathTooLongError` | Target path/filename exceeds OS/FS length limits | `truncateFileNameAndRedirect`, `redirectTo`, `logAndSkip`, `failFast` |
| | `InvalidTargetNameError` | Illegal characters or reserved OS filename | `sanitizeFileNameAndRedirect`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetDirectoryMissingError` | Parent directory of target does not exist | `createDirectoriesAndRetry`, `logAndSkip`, `failFast` |
| | `TargetNotWritableError` | Target directory is not writable | `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetIsDirectoryError` | Target path already exists as a directory | `renameWithNumericSuffix`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetAlreadyExistsError` | Target file already exists | `overwrite`, `overwriteIfNewer`, `overwriteIfDifferentSize`, `renameWithNumericSuffix`, `renameWithTimestampSuffix`, `deleteSourceIfDuplicate`, `skip`, `failFast` |
| | `TargetReadOnlyError` | Existing target is read-only when overwriting | `clearTargetReadOnlyAndRetry`, `renameWithNumericSuffix`, `logAndSkip`, `failFast` |
| | `TargetLockedError` | Target file is locked by another process | `retryWithExponentialBackoff`, `renameWithNumericSuffix`, `logAndSkip`, `failFast` |
| | `InsufficientDiskSpaceError` | Not enough usable space (+ reserve) on target `FileStore` | `waitAndRetry`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetFileSizeLimitError` | File exceeds target filesystem limit (e.g. > 4 GB on FAT32) | `redirectTo`, `logAndSkip`, `failFast` |
| **Transfer** | `FileTransferError` | Unclassified I/O failure during transfer or rename | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `SourceModifiedDuringTransferError` | Source size or `lastModifiedTime` changed mid-copy | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `PostCopyVerificationError` | Byte-by-byte verification after copy detected a mismatch | `retry`, `logAndSkip`, `failFast` |
| | `AttributePreservationError` | Non-fatal error copying timestamps/POSIX/DOS attributes | `ignoreAttributeError`, `failFast` |
| | `SourceDeleteAfterMoveError` | Target committed safely, but deleting source failed | `clearReadOnlyAndRetry`, `retryWithExponentialBackoff`, `rollbackTarget`, `keepCopy`, `failFast` |
| | `HandlerExecutionError` | A registered error handler itself threw an exception or returned an unsupported `Resolution` | `failFast`, `logAndSkip` |
| **Custom** | `CustomFileError` | User-defined error types (e.g. from custom `FileChecker`) | Any custom or universal `Handlers.*` |

---

## License

Licensed under the [Apache License, Version 2.0](LICENSE).

<!-- RU:START -->
---

## Обзор (RU)

`Filer` — неблокирующая Java 21 библиотека для надёжного копирования и перемещения одного файла с валидацией содержимого, расширяемой обработкой ошибок и встроенным механизмом backpressure.

### Ключевые возможности

- **Чистая Java 21 без лишних зависимостей** — без Lombok и Apache Commons; используются стандартные `java.nio.file`, `AsynchronousFileChannel` и Virtual Threads.
- **Неблокирующий реактивный подход** — `copy(...)` и `move(...)` немедленно возвращают `CompletableFuture<OperationResult>`, не блокируя поток вызывающей стороны.
- **Встроенный backpressure** — лимит одновременных операций (`maxConcurrency = 5` по умолчанию), ограниченная очередь ожидания (`maxPendingOperations = 1024`) и настраиваемая `BackpressureStrategy` (`BLOCK_CALLER` по умолчанию, а также `REJECT` и `UNBOUNDED`).
- **Автоподбор размера I/O буфера (`AUTO`)** — `BufferSizePolicy.auto()` выравнивает `DirectByteBuffer` по размерам блоков ФС источника и назначения (`FileStore.getBlockSize()`) и масштабирует окно под размер файла.
- **Типизированная иерархия ошибок + prebuilt и кастомные обработчики** — каждый класс ошибки представлен типом `FileError` (плюс `CustomFileError` для пользовательских ошибок).
- **Безопасная атомарная фиксация** — копирование и перенос между разными ФС идут через `.filer-<id>.tmp` с опциональной побайтовой проверкой, переносом атрибутов и атомарным переименованием; исходник при `MOVE` удаляется только после успешной фиксации результата.
- **Фокус на одном файле** — `Filer` работает с одним файлом за вызов; обход каталогов остаётся на вызывающей стороне (примеры есть в тестах).

### Пайплайн обработки файла

![Блок-схема пайплайна Filer](.github/assets/flow-pipeline-ru.svg)

### Модель обработки ошибок

![Схема обработки ошибок Filer](.github/assets/flow-error-handling-ru.svg)

### Классы ошибок и встроенные обработчики (`Handlers.*`)

| Категория | Класс ошибки | Когда возникает | Встроенные обработчики |
| :--- | :--- | :--- | :--- |
| **Аргументы** | `NullArgumentError` | `source == null` или `destination == null` | `failFast`, `logAndSkip` |
| | `SameFileError` | `source` и `target` — один и тот же файл (кроме смены регистра имени) | `skip`, `failFast` |
| | `BackpressureRejectedError` | Очередь ожидания переполнена при `BackpressureStrategy.REJECT` | `failFast`, `logAndSkip` |
| **Источник** | `SourceNotFoundError` | Исходный файл не существует | `logAndSkip`, `failFast` |
| | `SourceNotRegularFileError` | `source` — каталог или спецфайл | `logAndSkip`, `failFast` |
| | `SymlinkError` / `BrokenSymlinkError` | Симлинк (при `SymlinkPolicy.ERROR`) или битый симлинк | `logAndSkip`, `deleteSource`, `failFast` |
| | `SourceAccessDeniedError` | Нет прав ОС на чтение/удаление `source` | `logAndSkip`, `failFast` |
| | `SourceLockedError` | `source` заблокирован другим процессом (sharing violation) | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `SourceReadOnlyError` | `source` имеет флаг read-only при `MOVE` | `clearReadOnlyAndRetry`, `copyInsteadOfMove`, `logAndSkip`, `failFast` |
| | `EmptySourceFileError` | Размер исходного файла `0` байт | `deleteSource`, `moveToQuarantine`, `allowProceed`, `logAndSkip`, `failFast` |
| | `SourceTooLargeError` | Размер превышает `maxFileSize` | `logAndSkip`, `moveToQuarantine`, `failFast` |
| | `SourceDeleteError` | Ошибка удаления файла, совпавшего с паттерном удаления | `clearReadOnlyAndRetry`, `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| **Валидация** | `UnsupportedExtensionError` | Проверка контента включена, но нет `FileChecker` для расширения | `allowProceed`, `logAndSkip`, `moveToQuarantine`, `deleteSource`, `failFast` |
| | `CorruptedFileError` | `FileChecker` признал файл повреждённым | `moveToQuarantine`, `deleteSource`, `logAndSkip`, `failFast` |
| | `CheckerExecutionError` | Технический сбой при работе чекера (напр., нет `ffmpeg`) | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| **Назначение** | `PathTooLongError` | Путь или имя файла превышает лимит ОС/ФС | `truncateFileNameAndRedirect`, `redirectTo`, `logAndSkip`, `failFast` |
| | `InvalidTargetNameError` | Запрещённые символы или зарезервированное имя ОС | `sanitizeFileNameAndRedirect`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetDirectoryMissingError` | Родительский каталог `target` не существует | `createDirectoriesAndRetry`, `logAndSkip`, `failFast` |
| | `TargetNotWritableError` | Каталог назначения недоступен для записи | `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetIsDirectoryError` | По пути `target` уже существует каталог | `renameWithNumericSuffix`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetAlreadyExistsError` | Целевой файл уже существует | `overwrite`, `overwriteIfNewer`, `overwriteIfDifferentSize`, `renameWithNumericSuffix`, `renameWithTimestampSuffix`, `deleteSourceIfDuplicate`, `skip`, `failFast` |
| | `TargetReadOnlyError` | Существующий `target` имеет флаг read-only при перезаписи | `clearTargetReadOnlyAndRetry`, `renameWithNumericSuffix`, `logAndSkip`, `failFast` |
| | `TargetLockedError` | `target` заблокирован другим процессом | `retryWithExponentialBackoff`, `renameWithNumericSuffix`, `logAndSkip`, `failFast` |
| | `InsufficientDiskSpaceError` | Недостаточно свободного места (+ резерв) на целевом `FileStore` | `waitAndRetry`, `redirectTo`, `logAndSkip`, `failFast` |
| | `TargetFileSizeLimitError` | Размер превышает предел целевой ФС (напр. > 4 ГБ на FAT32) | `redirectTo`, `logAndSkip`, `failFast` |
| **Перенос** | `FileTransferError` | Прочая ошибка I/O при копировании/переименовании | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `SourceModifiedDuringTransferError` | `source` изменился (размер/mtime) во время копирования | `retryWithExponentialBackoff`, `logAndSkip`, `failFast` |
| | `PostCopyVerificationError` | Побайтовая верификация после копирования выявила расхождение | `retry`, `logAndSkip`, `failFast` |
| | `AttributePreservationError` | Нефатальная ошибка копирования дат/атрибутов файла | `ignoreAttributeError`, `failFast` |
| | `SourceDeleteAfterMoveError` | Копия зафиксирована, но `source` не удалось удалить | `clearReadOnlyAndRetry`, `retryWithExponentialBackoff`, `rollbackTarget`, `keepCopy`, `failFast` |
| | `HandlerExecutionError` | Сам обработчик бросил исключение или вернул недопустимое `Resolution` | `failFast`, `logAndSkip` |
| **Кастомные** | `CustomFileError` | Пользовательские классы ошибок (напр., из кастомных `FileChecker`) | Любые кастомные или универсальные `Handlers.*` |
<!-- RU:END -->
