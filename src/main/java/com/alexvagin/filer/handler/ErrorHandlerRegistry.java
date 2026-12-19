package com.alexvagin.filer.handler;

import com.alexvagin.filer.error.FileError;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

/**
 * EN: Immutable registry mapping {@link FileError} classes and categories to {@link ErrorHandler} instances.
 * Lookup proceeds from most-specific to least-specific: exact error class → direct superinterfaces/superclasses
 * (e.g. {@code TargetError}, {@code CustomFileError}) → {@code FileError.class} → default fallback ({@code failFast}).
 * If a handler returns {@link Resolution#pass()}, resolution automatically continues up the hierarchy.
 * <p>
 * RU: Неизменяемый реестр соответствий классов и категорий {@link FileError} с обработчиками {@link ErrorHandler}.
 * Поиск идёт от более конкретного к общему: точный класс → родительские категории ({@code TargetError},
 * {@code CustomFileError}) → {@code FileError.class} → дефолтный fallback ({@code failFast}).
 * Если обработчик вернул {@link Resolution#pass()}, поиск автоматически продолжается выше по иерархии.
 */
public final class ErrorHandlerRegistry {

    private final Map<Class<? extends FileError>, ErrorHandler<? extends FileError>> handlers;
    private final ErrorHandler<FileError> defaultHandler;

    private ErrorHandlerRegistry(
            Map<Class<? extends FileError>, ErrorHandler<? extends FileError>> handlers,
            ErrorHandler<FileError> defaultHandler
    ) {
        this.handlers = Collections.unmodifiableMap(new LinkedHashMap<>(handlers));
        this.defaultHandler = Objects.requireNonNull(defaultHandler, "defaultHandler must not be null");
    }

    public static Builder builder() {
        return new Builder();
    }

    public static ErrorHandlerRegistry defaults() {
        return builder().build();
    }

    /**
     * EN: Invokes the most specific matching handler (falling through on {@link Resolution#pass()}).
     * RU: Вызывает наиболее специфичный подходящий обработчик (с проваливанием при {@link Resolution#pass()}).
     */
    @SuppressWarnings("unchecked")
    public Resolution resolve(FileError error, ErrorContext context) throws Exception {
        Objects.requireNonNull(error, "error must not be null");
        for (Class<?> candidate : hierarchyOrder(error.getClass())) {
            ErrorHandler<FileError> handler = (ErrorHandler<FileError>) handlers.get(candidate);
            if (handler != null) {
                Resolution resolution = handler.handle(error, context);
                if (resolution != null && !(resolution instanceof Resolution.Pass)) {
                    return resolution;
                }
            }
        }
        Resolution fallback = defaultHandler.handle(error, context);
        return (fallback == null || fallback instanceof Resolution.Pass) ? Resolution.fail(error.cause()) : fallback;
    }

    /**
     * EN: Computes breadth-first type hierarchy order (exact class → parent classes & interfaces → {@link FileError}).
     * RU: Вычисляет порядок обхода иерархии типов в ширину (точный класс → родители и интерфейсы → {@link FileError}).
     */
    private static List<Class<?>> hierarchyOrder(Class<?> start) {
        List<Class<?>> result = new ArrayList<>();
        Set<Class<?>> visited = new LinkedHashSet<>();
        Queue<Class<?>> queue = new ArrayDeque<>();
        queue.add(start);
        visited.add(start);

        while (!queue.isEmpty()) {
            Class<?> current = queue.poll();
            if (FileError.class.isAssignableFrom(current)) {
                result.add(current);
            }
            Class<?> superClass = current.getSuperclass();
            if (superClass != null && FileError.class.isAssignableFrom(superClass) && visited.add(superClass)) {
                queue.add(superClass);
            }
            for (Class<?> iface : current.getInterfaces()) {
                if (FileError.class.isAssignableFrom(iface) && visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return result;
    }

    public static final class Builder {
        private final Map<Class<? extends FileError>, ErrorHandler<? extends FileError>> map = new LinkedHashMap<>();
        private ErrorHandler<FileError> defaultHandler = Handlers.failFast();

        public <E extends FileError> Builder register(Class<E> errorType, ErrorHandler<? super E> handler) {
            Objects.requireNonNull(errorType, "errorType must not be null");
            Objects.requireNonNull(handler, "handler must not be null");
            @SuppressWarnings("unchecked")
            ErrorHandler<E> typed = (ErrorHandler<E>) handler;
            map.put(errorType, typed);
            return this;
        }

        public Builder defaultHandler(ErrorHandler<FileError> defaultHandler) {
            this.defaultHandler = Objects.requireNonNull(defaultHandler, "defaultHandler must not be null");
            return this;
        }

        public ErrorHandlerRegistry build() {
            return new ErrorHandlerRegistry(map, defaultHandler);
        }
    }
}
