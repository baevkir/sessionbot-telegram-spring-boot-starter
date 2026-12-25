package io.github.baevkir.sessionbot.annotation;

import io.github.baevkir.sessionbot.form.FormSummary;
import io.github.baevkir.sessionbot.form.FormValues;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a parameter record whose fields are asked together. As a questionnaire, the default, each field is asked in
 * its own message and can be changed until the command runs; as a {@link Layout#CARD card}, every field shows on one
 * message with a value, and the method runs on Save.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Form {

    Layout layout() default Layout.QUESTIONS;

    /** A card's first line; a {@code {key}} label is resolved in the viewer's language. */
    String title() default "";

    /** A bean that writes a card's text in place of a line per field; the interface itself means none. */
    Class<? extends FormSummary> summary() default FormSummary.class;

    /** A bean that gives a card's starting values as a whole record; the interface itself means none. */
    @SuppressWarnings("rawtypes")
    Class<? extends FormValues> values() default FormValues.class;

    /** How a form is shown. */
    enum Layout {
        /** Each field asked in its own message, the command running once every field is answered. */
        QUESTIONS,
        /** One message holding every field with its value, the method running on Save. */
        CARD
    }
}
