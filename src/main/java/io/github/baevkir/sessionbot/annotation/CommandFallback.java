package io.github.baevkir.sessionbot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the method of a {@link BotCommand} that takes every call no {@link CommandMethod} template matches, such
 * as a tap on an old button, instead of the library's "options are not supported" prompt. It takes what a
 * {@code @CommandMethod} can except {@link Parameter}s, and reads the answers from the {@code CommandContext}. A
 * command has at most one.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CommandFallback {
}
