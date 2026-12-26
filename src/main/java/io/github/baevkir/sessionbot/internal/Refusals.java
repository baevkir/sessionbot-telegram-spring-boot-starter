package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.error.Refusal;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.text.Text;
import lombok.extern.slf4j.Slf4j;

import java.util.HashSet;
import java.util.Optional;

/** Finds a {@link Refusal} in a failure and resolves the text it shows. */
@Slf4j
final class Refusals {

    private Refusals() {
    }

    /** The first refusal in the error's cause chain; a cause that loops back ends the chain. */
    static Optional<Refusal> in(Throwable error) {
        var seen = new HashSet<Throwable>();
        for (var current = error; current != null && seen.add(current); current = current.getCause()) {
            if (current instanceof Refusal refusal) {
                return Optional.of(refusal);
            }
        }
        return Optional.empty();
    }

    /** The refusal's text in the viewer's language; the generic error, with a WARN, when a label is missing. */
    static Text text(Refusal refusal, CommandContext context, BotLabels labels) {
        try {
            return labels.resolveLabels(refusal.text(), context.getUser());
        } catch (RuntimeException unresolved) {
            log.warn("The refusal {} in chat {} cannot be resolved, so the generic error is shown",
                refusal.getMessage(), context.getChatId(), unresolved);
            return Text.of(labels.errorGeneric(context));
        }
    }
}
