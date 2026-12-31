package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CommandFallback;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.guard.Guarded;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;

import java.lang.reflect.Method;

/** Startup checks of where a {@link Guarded} stands: on a class, or on an {@code @OnCommand} or {@code @OnCallback}. */
final class GuardChecks {

    private GuardChecks() {
    }

    /** Whether the method carries {@link Guarded}, directly, through an overridden method or as a meta-annotation. */
    static boolean isGuarded(Method method) {
        return MergedAnnotations.from(method, SearchStrategy.TYPE_HIERARCHY).isPresent(Guarded.class);
    }

    /** Fails with an {@link IllegalStateException} naming a guarded method that no guard is read from. */
    static void checkPlacement(Class<?> beanType, Method method) {
        if (isGuarded(method) && MethodCommand.declaration(method) == null
            && !AnnotatedElementUtils.hasAnnotation(method, OnCallback.class)) {
            var rule = AnnotatedElementUtils.hasAnnotation(method, CommandFallback.class)
                ? "a @CommandFallback runs under its command's guards; leave the guard off it"
                : "a guard goes on the class or on an @OnCommand or @OnCallback method";
            throw new IllegalStateException(beanType.getSimpleName() + "." + method.getName()
                + " is @Guarded, but " + rule);
        }
    }
}
