package io.github.baevkir.sessionbot.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.form.FormContext;

import java.util.Optional;
import java.util.Set;

/** The {@link FormContext} of a conversation's card: its answers by path, a hidden member's read as empty. */
final class CardContext implements FormContext {

    private final ConversationState conversation;
    private final MethodDescriptor method;
    private final Set<String> hiddenPaths;
    private final ObjectMapper mapper;
    /** The {@code @OnCallback} method's action type; {@code null} for a command. */
    private final ActionType action;

    CardContext(ConversationState conversation, MethodDescriptor method, Set<String> hiddenPaths, ObjectMapper mapper,
                ActionType action) {
        this.conversation = conversation;
        this.method = method;
        this.hiddenPaths = hiddenPaths;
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
        if (position == null || hidden(path)) {
            return Optional.empty();
        }
        var answers = conversation.getCommittedAnswers();
        return position < answers.size() ? Optional.ofNullable(answers.get(position)) : Optional.empty();
    }

    @Override
    public <T> Optional<T> value(String path, Class<T> type) {
        return answer(path)
            .filter(answer -> !answer.isEmpty() && !CommandConstants.NULL_ANSWER.equals(answer))
            .map(answer -> mapper.convertValue(answer, type));
    }

    /** Whether the member at {@code path}, or a group it is in, is hidden. */
    private boolean hidden(String path) {
        return hiddenPaths.stream()
            .anyMatch(hiddenPath -> path.equals(hiddenPath) || path.startsWith(hiddenPath + "."));
    }
}
