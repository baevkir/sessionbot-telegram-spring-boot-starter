package io.github.baevkir.sessionbot.form;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.internal.ConversationState;

import java.util.Optional;

/**
 * An open card as its beans read it: its conversation, the action it was opened with, and its answers by path
 * ({@code "title"}, {@code "schedule.time"}), as the record would get them.
 */
public interface FormContext {

    CommandContext context();

    /** The {@code @OnCallback} action the card was opened with. */
    <A> Optional<A> action(Class<A> type);

    /** The field's answer as given; empty when it has none or is hidden. */
    Optional<String> answer(String path);

    /** The field's answer converted as the record will get it. */
    <T> Optional<T> value(String path, Class<T> type);

    /** The card open in {@code context}; empty outside one. */
    static Optional<FormContext> of(CommandContext context) {
        return context instanceof ConversationState conversation ? conversation.formContext() : Optional.empty();
    }
}
