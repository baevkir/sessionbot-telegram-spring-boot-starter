package io.github.baevkir.sessionbot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a record a button carries as its action, handled by an {@link OnCallback} method. The
 * components travel by position: one appended later is {@code null} on older buttons that carry no
 * {@code @Parameter} answers, while dropping or reordering one needs a new key.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CallbackAction {

    /** The hidden command the action travels as; keep it short, since callback data is at most 64 bytes. */
    String value();
}
