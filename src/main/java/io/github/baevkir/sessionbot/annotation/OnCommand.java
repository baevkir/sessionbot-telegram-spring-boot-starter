package io.github.baevkir.sessionbot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a bean method as a command. It takes what a {@code @CommandMethod} can, its {@link Parameter}s asked in
 * declaration order. The methods of one bean that share a name are one command, told apart by their number of
 * {@code @Parameter}s.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OnCommand {

    /** The command's name. */
    String value();

    /** Shown in {@code /help} and the menus; a visible command needs one, on any of its methods. */
    String description() default "";

    boolean hidden() default false;

    /**
     * Marked ephemeral in the menu: picked from it in a group, the command reaches the bot as an ephemeral message
     * and its conversation stays private to its member.
     */
    boolean ephemeral() default false;
}
