package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.MessageRef;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a handler wants done, as a value: steps the library carries out in order, and an answer to the tap (a toast
 * or an alert), sent first. A step that names no {@link MessageRef} acts in the chat of the command that returned
 * it. Immutable.
 */
@EqualsAndHashCode
@ToString
public final class Response {

    private static final Response EMPTY = new Response(List.of(), null);

    private final List<Step> steps;
    private final Answer answer;

    private Response(List<Step> steps, Answer answer) {
        this.steps = steps;
        this.answer = answer;
    }

    /** Edits the card the conversation was opened from, else sends a new message. */
    public static Response onCard(Screen screen) {
        return of(new OnCard(screen));
    }

    /** Sends a new message; in a private conversation, only to its member. */
    public static Response send(Screen screen) {
        return of(new Send(screen));
    }

    /**
     * Sends a new message only the member who acts sees, as a reply to their tap or ephemeral message; nothing when
     * Telegram refuses it. In a private chat, as {@link #send}.
     */
    public static Response sendEphemeral(Screen screen) {
        return of(new SendEphemeral(screen));
    }

    /**
     * Shows the screen in place of the tapped card, for the tapper only, when the update is a tap on the card the
     * conversation was opened from; otherwise as {@link #sendEphemeral}. In a private chat, as {@link #onCard}.
     */
    public static Response onCardEphemeral(Screen screen) {
        return of(new OnCardEphemeral(screen));
    }

    /** Edits the message, else sends a new one. */
    public static Response edit(int messageId, Screen screen) {
        return of(new Edit(messageId, screen));
    }

    /** Deletes the card the conversation was opened from; one too old to delete loses its keyboard instead. */
    public static Response deleteCard() {
        return of(new DeleteCard());
    }

    /** Deletes the messages; one too old to delete loses its keyboard instead. */
    public static Response delete(Collection<Integer> messageIds) {
        return of(new Delete(List.copyOf(messageIds)));
    }

    /** Edits the message, of any kind, else sends a new one where it was. */
    public static Response edit(MessageRef card, Screen screen) {
        return of(new Show(card, screen));
    }

    /** Deletes the messages, of any kind; one Telegram will not delete, or an inline-mode one, loses its keyboard. */
    public static Response delete(MessageRef... messages) {
        return of(new Remove(Arrays.asList(messages)));
    }

    /**
     * Opens the command as if the member typed it, with these answers given by name (a path for a card's field), after
     * the response's other steps. Only a bare handler's response opens it; any other drops it with a WARN.
     */
    public static Response start(String command, Map<String, String> answers) {
        return of(new Start(command, answers));
    }

    /**
     * Sends the placeholder, as {@link #send} does, unless the result comes within
     * {@code sessionbot.telegram.progress-delay}, and shows the result's first screen on it; Telegram's "typing" shows
     * until the result comes. A failing result deletes the placeholder and is the command's error.
     */
    public static Response progress(Screen placeholder, Mono<Response> result) {
        return of(new Progress(placeholder, result, false));
    }

    /** As {@link #progress}, with the placeholder shown as {@link #onCard} shows a screen. */
    public static Response progressOnCard(Screen placeholder, Mono<Response> result) {
        return of(new Progress(placeholder, result, true));
    }

    /**
     * Sends the home card, as {@link #send} does: a button for each command the menu lists for the member that has an
     * {@code @OnCommand(button = …)}. Nothing when there is none.
     */
    public static Response home() {
        return of(new Home());
    }

    /** No step, for a response that only answers the tap. */
    public static Response empty() {
        return EMPTY;
    }

    /**
     * Answers the tap with a toast, replacing an earlier answer. It is only ever the answer to a tap: when the
     * update that completes the handler is not one, it is dropped.
     */
    public Response toast(String text) {
        return new Response(steps, new Answer(text, false));
    }

    /** Answers the tap with an alert the user dismisses, replacing an earlier answer. */
    public Response alert(String text) {
        return new Response(steps, new Answer(text, true));
    }

    /** These steps, then the other response's; this answer, else the other's. */
    public Response then(Response next) {
        var all = new ArrayList<>(steps);
        all.addAll(next.steps);
        return new Response(List.copyOf(all), answer != null ? answer : next.answer);
    }

    public List<Step> steps() {
        return steps;
    }

    public Optional<Answer> answer() {
        return Optional.ofNullable(answer);
    }

    private static Response of(Step step) {
        return new Response(List.of(step), null);
    }

    /** One thing a response does. */
    public sealed interface Step permits OnCard, Send, SendEphemeral, OnCardEphemeral, Edit, DeleteCard, Delete, Show,
        Remove, Start, Progress, Home {
    }

    public record OnCard(Screen screen) implements Step {
        public OnCard {
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record Send(Screen screen) implements Step {
        public Send {
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record SendEphemeral(Screen screen) implements Step {
        public SendEphemeral {
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record OnCardEphemeral(Screen screen) implements Step {
        public OnCardEphemeral {
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record Edit(int messageId, Screen screen) implements Step {
        public Edit {
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record DeleteCard() implements Step {
    }

    public record Delete(List<Integer> messageIds) implements Step {
        public Delete {
            messageIds = List.copyOf(messageIds);
        }
    }

    public record Show(MessageRef card, Screen screen) implements Step {
        public Show {
            Objects.requireNonNull(card, "card");
            Objects.requireNonNull(screen, "screen");
        }
    }

    public record Remove(List<MessageRef> messages) implements Step {
        public Remove {
            messages = List.copyOf(messages);
        }
    }

    public record Start(String command, Map<String, String> answers) implements Step {
        public Start {
            Objects.requireNonNull(command, "command");
            answers = Map.copyOf(answers);
        }
    }

    public record Home() implements Step {
    }

    /** A placeholder shown while the result is on its way: sent, or on the card when {@code onCard}. */
    public record Progress(Screen placeholder, Mono<Response> result, boolean onCard) implements Step {
        public Progress {
            Objects.requireNonNull(placeholder, "placeholder");
            Objects.requireNonNull(result, "result");
        }
    }

    /** The answer to the tap: a toast, or an alert when {@code alert}. */
    public record Answer(String text, boolean alert) {
        public Answer {
            Objects.requireNonNull(text, "text");
        }
    }
}
