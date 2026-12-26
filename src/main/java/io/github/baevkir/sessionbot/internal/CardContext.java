package io.github.baevkir.sessionbot.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.form.FormContext;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/** The {@link FormContext} of a conversation's card: its answers by path, a hidden member's read as empty. */
final class CardContext implements FormContext {

    private final ConversationState conversation;
    private final MethodDescriptor method;
    private final ObjectMapper mapper;
    /** The {@code @OnCallback} method's action type; {@code null} for a command. */
    private final ActionType action;
    /** The members the latest evaluation of the conditions hid, growing while one runs. */
    private final Set<String> hiddenPaths = new LinkedHashSet<>();

    CardContext(ConversationState conversation, MethodDescriptor method, ObjectMapper mapper, ActionType action) {
        this.conversation = conversation;
        this.method = method;
        this.mapper = mapper;
        this.action = action;
    }

    @Override
    public CommandContext context() {
        return conversation;
    }

    @Override
    public <A> Optional<A> action(Class<A> type) {
        if (action == null) {
            return Optional.empty();
        }
        return action.decode(conversation.getCommittedAnswers()).filter(type::isInstance).map(type::cast);
    }

    @Override
    public Optional<String> answer(String path) {
        var position = method.getPlaceholderIndexes().get(path);
        if (position == null || isHidden(path)) {
            return Optional.empty();
        }
        var answers = conversation.getCommittedAnswers();
        return position < answers.size() ? Optional.ofNullable(answers.get(position)) : Optional.empty();
    }

    @Override
    public <T> Optional<T> value(String path, Class<T> type) {
        return answer(path)
            .filter(answer -> !answer.isEmpty() && !CommandConstants.NULL_ANSWER.equals(answer))
            .flatMap(answer -> converted(answer, type));
    }

    MethodDescriptor method() {
        return method;
    }

    /** Whether the member at {@code path}, or a group it is in, is hidden. */
    boolean isHidden(String path) {
        return CardForm.isHidden(path, hiddenPaths);
    }

    Set<String> hiddenPaths() {
        return Set.copyOf(hiddenPaths);
    }

    /** Starts an evaluation: every member reads its answer until a condition hides it. */
    void showAll() {
        hiddenPaths.clear();
    }

    void hide(String path) {
        hiddenPaths.add(path);
    }

    /** The answer as the record would get it; empty when it does not convert, as a rejected answer does not. */
    private <T> Optional<T> converted(String answer, Class<T> type) {
        try {
            return Optional.ofNullable(mapper.convertValue(answer, type));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
