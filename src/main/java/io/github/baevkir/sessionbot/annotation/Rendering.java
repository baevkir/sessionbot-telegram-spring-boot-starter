package io.github.baevkir.sessionbot.annotation;

import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterRenderer;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** How a {@link Parameter} is prompted for; only usable as a member of {@code @Parameter}. */
@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface Rendering {
    String name() default "defaultParameterRenderer";
    Class<? extends ParameterRenderer> type() default ParameterRenderer.class;
    RenderingOption[] options() default {};

    /** A bean that computes the options for the conversation, instead of {@link #options()}. */
    Class<? extends OptionsProvider> optionsProvider() default OptionsProvider.class;

    /** Accept nothing but the options' values: any other answer is asked again. An enum parameter always is. */
    boolean onlyOptions() default false;
}
