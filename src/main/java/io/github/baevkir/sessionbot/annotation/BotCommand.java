package io.github.baevkir.sessionbot.annotation;

import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

import java.lang.annotation.*;

@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Component
public @interface BotCommand {
    /** The command id, which is also the bean's name. */
    @AliasFor(annotation = Component.class)
    String value();
    String description() default "";
    boolean hidden() default false;
}
