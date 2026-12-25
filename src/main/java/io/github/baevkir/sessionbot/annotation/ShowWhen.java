package io.github.baevkir.sessionbot.annotation;

import io.github.baevkir.sessionbot.form.FormCondition;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Shows a card's field or group only while the condition bean holds; hidden, it is {@code null} in the record. */
@Target(ElementType.RECORD_COMPONENT)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ShowWhen {

    Class<? extends FormCondition> value();
}
