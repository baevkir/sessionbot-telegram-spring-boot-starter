package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.Guarded;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.util.ClassUtils;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** Collects every {@link Guarded} on a command class or method - direct, inherited or meta-present. */
public final class GuardResolver {

    private GuardResolver() {
    }

    public static List<Class<? extends CommandGuard>> guardTypes(Class<?> commandType) {
        return guardsOf(ClassUtils.getUserClass(commandType)).distinct().toList();
    }

    /**
     * The guards of a method on a bean of {@code beanType}: the bean's first, then the method's own, read from the
     * bean's implementation of it, as a method found through an interface proxy is the interface's.
     */
    public static List<Class<? extends CommandGuard>> guardTypes(Class<?> beanType, Method method) {
        return Stream.concat(guardTypes(beanType).stream(),
            guardsOf(AopUtils.getMostSpecificMethod(method, beanType))).distinct().toList();
    }

    private static Stream<Class<? extends CommandGuard>> guardsOf(AnnotatedElement element) {
        return MergedAnnotations.from(element, SearchStrategy.TYPE_HIERARCHY)
            .stream(Guarded.class)
            .flatMap(annotation -> Arrays.stream(annotation.getClassArray("value")))
            .map(type -> type.asSubclass(CommandGuard.class));
    }
}
