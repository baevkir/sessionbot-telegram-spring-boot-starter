package io.github.baevkir.sessionbot.annotation;

import io.github.baevkir.sessionbot.form.FormValue;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A card field's starting value when no answer and no {@code values} record gives one: an answer, converted as any
 * answer is, or a provider bean; an empty answer is the field's "none".
 */
@Target(ElementType.RECORD_COMPONENT)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Default {

    String[] value() default {};

    /** A bean that gives the starting answer; the interface itself means none. */
    Class<? extends FormValue> provider() default FormValue.class;
}
