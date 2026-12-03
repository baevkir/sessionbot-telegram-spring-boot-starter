package io.github.baevkir.sessionbot.autoconfigure;

import org.springframework.context.annotation.Conditional;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Applies when the bot starts: {@code sessionbot.telegram.token} and {@code bot-username} are both set, not blank
 * and not {@code false}. Use it for application code that runs only with the bot.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnSessionBotCondition.class)
public @interface ConditionalOnSessionBot {
}
