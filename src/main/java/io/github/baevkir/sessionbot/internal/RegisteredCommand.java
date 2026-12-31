package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.guard.CommandGuard;
import org.reactivestreams.Publisher;
import org.slf4j.LoggerFactory;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.objects.User;

import java.util.List;
import java.util.Map;


public interface RegisteredCommand {
    /**
     * Get the identifier of this command
     *
     * @return the identifier
     */
    String getCommandIdentifier();

    /**
     * Get the description of this command, localized for the given user.
     *
     * @param user the caller to localize for; {@code null} for the bot-wide language (the default
     *             command menu)
     * @return the description as String
     */
    String getDescription(User user);

    /**
     * @return the true if bot command should not show in help
     */
    default boolean hidden() {
        return false;
    }

    /** Whether the menu marks the command ephemeral. */
    default boolean ephemeral() {
        return false;
    }

    /** The label of the command's button on the home card; empty when it has none. */
    default String button() {
        return "";
    }

    /**
     * @return the guards that must all permit a caller before this command is shown to or run for them;
     *         empty for an unrestricted command
     */
    default List<CommandGuard> guards() {
        return List.of();
    }

    /** Writes answers given by name, as {@code Response.start} gives them, into a conversation it opens; none here. */
    default void placeNamed(ConversationState conversation, Map<String, String> answers) {
        if (!answers.isEmpty()) {
            LoggerFactory.getLogger(RegisteredCommand.class).warn("Command '{}' takes no answers by name; {} dropped "
                + "in chat {}", getCommandIdentifier(), answers.keySet(), conversation.getChatId());
        }
    }

    /**
     * Runs one dispatch step of this command, advancing the conversation.
     *
     * @param conversation the chat's conversation state
     * @return the messages to send
     */
    Publisher<? extends PartialBotApiMethod<?>> process(ConversationState conversation);
}
