package io.github.baevkir.sessionbot.annotation;

import io.github.baevkir.sessionbot.form.FormValues;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A card's group: a record-typed component whose own components are fields of the card. A record-typed component
 * without {@code @Parameter} is a group without it too; this annotation gives the group its rules.
 */
@Target(ElementType.RECORD_COMPONENT)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Group {

    /** A bean that gives the group's starting values as a whole record; the interface itself means none. */
    @SuppressWarnings("rawtypes")
    Class<? extends FormValues> values() default FormValues.class;
}
