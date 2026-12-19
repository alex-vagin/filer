package com.alexvagin.filer.checkers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * EN: Validates video files by invoking {@code ffmpeg} to decode streams into the null muxer.
 * Redirects process output safely to prevent OS pipe deadlocks and supports execution timeouts.
 * <p>
 * RU: Проверяет видеофайлы запуском {@code ffmpeg} с декодированием в null-муксер.
 * Безопасно перенаправляет вывод процесса во избежание deadlock по буферам ОС и поддерживает таймаут.
 */
public class VideoFileChecker extends FileChecker {

    private static final Logger LOG = LoggerFactory.getLogger(VideoFileChecker.class);
    private static final List<String> DEFAULT_EXTENSIONS = List.of("mp4", "mkv", "mov", "avi", "webm", "m4v", "ts");
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);

    private final String ffmpegPath;
    private final Duration timeout;

    public VideoFileChecker() {
        this("ffmpeg", DEFAULT_EXTENSIONS, Long.MAX_VALUE, DEFAULT_TIMEOUT);
    }

    public VideoFileChecker(final String ffmpegPath) {
        this(ffmpegPath, DEFAULT_EXTENSIONS, Long.MAX_VALUE, DEFAULT_TIMEOUT);
    }

    private VideoFileChecker(String ffmpegPath, Collection<String> extensions, long maxBytes, Duration timeout) {
        super(extensions, maxBytes);
        this.ffmpegPath = Objects.requireNonNull(ffmpegPath, "ffmpegPath must not be null");
        this.timeout = Objects.requireNonNull(timeout, "timeout must not be null");
    }

    public static Builder builder() {
        return new Builder();
    }

    public String ffmpegPath() {
        return ffmpegPath;
    }

    public Duration timeout() {
        return timeout;
    }

    @Override
    public CheckResult check(final Path path) {
        CheckResult basicFailure = validateBasicPath(path);
        if (basicFailure != null) {
            return basicFailure;
        }
        ProcessBuilder pb = new ProcessBuilder(
                ffmpegPath, "-v", "error", "-i", path.toString(), "-f", "null", "-");
        // EN: Discard stdout/stderr pipes to prevent deadlock on verbose ffmpeg output.
        // RU: Перенаправляем stdout/stderr в DISCARD, чтобы избежать deadlock при большом выводе ffmpeg.
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);

        Process process = null;
        try {
            process = pb.start();
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return CheckResult.executionError(name(),
                        "ffmpeg timed out after " + timeout + " for file " + path, null);
            }
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                LOG.error("ffmpeg reported error for file {}: exit code {}", path, exitCode);
                return CheckResult.corrupted(name(), "ffmpeg exited with code " + exitCode);
            }
            return CheckResult.valid(name());
        } catch (InterruptedException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            return CheckResult.executionError(name(), "ffmpeg check interrupted", e);
        } catch (IOException e) {
            LOG.error("Failed to launch ffmpeg executable '{}'", ffmpegPath, e);
            return CheckResult.executionError(name(), "Unable to start ffmpeg: " + e.getMessage(), e);
        }
    }

    /**
     * EN: Fluent builder for {@link VideoFileChecker}.
     * RU: Fluent-строитель для {@link VideoFileChecker}.
     */
    public static final class Builder {
        private String ffmpegPath = "ffmpeg";
        private Collection<String> extensions = DEFAULT_EXTENSIONS;
        private long maxBytes = Long.MAX_VALUE;
        private Duration timeout = DEFAULT_TIMEOUT;

        public Builder ffmpegPath(String ffmpegPath) {
            this.ffmpegPath = Objects.requireNonNull(ffmpegPath, "ffmpegPath must not be null");
            return this;
        }

        public Builder extensions(Collection<String> extensions) {
            this.extensions = Objects.requireNonNull(extensions, "extensions must not be null");
            return this;
        }

        public Builder maxBytes(long maxBytes) {
            this.maxBytes = maxBytes;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = Objects.requireNonNull(timeout, "timeout must not be null");
            return this;
        }

        public VideoFileChecker build() {
            return new VideoFileChecker(ffmpegPath, extensions, maxBytes, timeout);
        }
    }
}
