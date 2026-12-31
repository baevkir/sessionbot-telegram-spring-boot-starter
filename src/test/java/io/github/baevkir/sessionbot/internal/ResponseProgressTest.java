package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.screen.Media;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ResponseProgressTest {

    private static final String CHAT = String.valueOf(CHAT_ID);
    private static final Duration SLOW = Duration.ofSeconds(3);

    private final Screen placeholder = Screen.of(Text.of("Working"));
    private MessageSender sender;
    private ResponseExecutor executor;

    @BeforeEach
    void setUp() {
        sender = mock(MessageSender.class);
        when(sender.send(any())).thenReturn(Mono.just(Fixtures.message(CHAT_ID, 101, "Working")));
        when(sender.edit(any())).thenReturn(Mono.empty());
        when(sender.execute(any())).thenReturn(Mono.empty());
        when(sender.delete(anyString(), anyInt())).thenReturn(Mono.empty());
        var labels = Fixtures.labels(Locale.ENGLISH);
        var renderer = new ScreenRenderer(labels, type -> true);
        executor = new ResponseExecutor(renderer, new MessageScreenSender(sender, renderer), sender, labels,
            Duration.ofSeconds(1));
    }

    @Test
    void aSlowResultReplacesThePlaceholder() {
        var result = Response.send(screen("Done")).then(Response.send(screen("More")));
        var subscriptions = new AtomicInteger();

        StepVerifier.withVirtualTime(() -> executor.execute(Response.progress(placeholder, Mono.defer(() -> {
                subscriptions.incrementAndGet();
                return slow(result);
            })), typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        assertThat(subscriptions).hasValue(1);
        var order = inOrder(sender);
        order.verify(sender).send(argThat(method -> text(method).equals("Working")));
        order.verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 101 && edit.getText().equals("Done")));
        order.verify(sender).send(argThat(method -> text(method).equals("More")));
    }

    @Test
    void aFastResultSkipsThePlaceholder() {
        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progress(placeholder, Mono.just(Response.send(screen("Done")))), typed()))
            .thenAwait(SLOW)
            .verifyComplete();

        verify(sender).send(argThat(method -> text(method).equals("Done")));
        verify(sender, never()).send(argThat(method -> text(method).equals("Working")));
        verify(sender, never()).edit(any());
    }

    @Test
    void aFailingResultDeletesThePlaceholderAndFails() {
        StepVerifier.withVirtualTime(() -> executor.execute(Response.progress(placeholder,
                Mono.delay(SLOW).then(Mono.<Response>error(new IllegalStateException("broken")))), typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .expectErrorMatches(error -> error instanceof IllegalStateException && error.getMessage().equals("broken"))
            .verify();

        verify(sender).delete(CHAT, 101);
    }

    @Test
    void aResultWithoutAScreenDeletesThePlaceholder() {
        StepVerifier.withVirtualTime(() -> executor.execute(Response.progress(placeholder, slow(Response.empty())),
                typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender).delete(CHAT, 101);
        verify(sender, never()).edit(any());
    }

    @Test
    void anAlbumDeletesThePlaceholderAndIsSent() {
        var album = Screen.album(Screen.photo(Media.id("a")), Screen.photo(Media.id("b")));
        when(sender.sendMediaGroup(any())).thenReturn(Mono.just(List.of(Fixtures.message(CHAT_ID, 11, ""),
            Fixtures.message(CHAT_ID, 12, ""))));

        StepVerifier.withVirtualTime(() -> executor.execute(Response.progress(placeholder, slow(Response.send(album))),
                typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender).delete(CHAT, 101);
        verify(sender).sendMediaGroup(any());
    }

    @Test
    void progressOnCardShowsThePlaceholderOnTheCard() {
        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progressOnCard(placeholder, slow(Response.onCard(screen("Done")))), tap()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        var order = inOrder(sender);
        order.verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 100 && edit.getText().equals("Working")));
        order.verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 100 && edit.getText().equals("Done")));
        verify(sender, never()).send(any());
    }

    @Test
    void anExplicitEditKeepsItsTarget() {
        var result = Response.edit(55, screen("Fifty-five")).then(Response.send(screen("Done")));

        StepVerifier.withVirtualTime(() -> executor.execute(Response.progress(placeholder, slow(result)), typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 55 && edit.getText().equals("Fifty-five")));
        verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 101 && edit.getText().equals("Done")));
    }

    @Test
    void aPrivateChatsScreenForTheMemberGoesOnThePlaceholder() {
        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progress(placeholder, slow(Response.sendEphemeral(screen("Done")))), typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 101 && edit.getText().equals("Done")));
        verify(sender, never()).delete(CHAT, 101);
    }

    @Test
    void aFailingResultRestoresTheCard() {
        StepVerifier.withVirtualTime(() -> executor.execute(Response.progressOnCard(placeholder,
                Mono.delay(SLOW).then(Mono.<Response>error(new IllegalStateException("broken")))), tap()))
            .thenAwait(SLOW.plusSeconds(1))
            .expectError(IllegalStateException.class)
            .verify();

        var order = inOrder(sender);
        order.verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 100 && edit.getText().equals("Working")));
        order.verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 100 && edit.getText().equals("question")));
        verify(sender, never()).delete(anyString(), anyInt());
    }

    @Test
    void aResultWithoutAScreenRestoresTheCard() {
        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progressOnCard(placeholder, slow(Response.empty().toast("Done"))), tap()))
            .thenAwait(SLOW.plusSeconds(1))
            .expectNextCount(1)
            .verifyComplete();

        verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 100 && edit.getText().equals("question")));
        verify(sender, never()).delete(anyString(), anyInt());
    }

    @Test
    void anInlineTapShowsNoTyping() {
        var inlineTap = CommandContext.of(Fixtures.inlineTapUpdate(1, "inline-1", "/x"));

        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progressOnCard(placeholder, slow(Response.onCard(screen("Done")))), inlineTap))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender, never()).execute(any());
        verify(sender, times(2)).edit(any());
    }

    @Test
    void aBlockingResultStillGetsThePlaceholder() {
        var labels = Fixtures.labels(Locale.ENGLISH);
        var renderer = new ScreenRenderer(labels, type -> true);
        var quick = new ResponseExecutor(renderer, new MessageScreenSender(sender, renderer), sender, labels,
            Duration.ofMillis(100));
        var blocking = Mono.fromCallable(() -> {
            Thread.sleep(600);
            return Response.send(screen("Done"));
        });

        StepVerifier.create(quick.execute(Response.progress(placeholder, blocking), typed()))
            .verifyComplete();

        verify(sender).send(argThat(method -> text(method).equals("Working")));
        verify(sender).edit(argThat(method -> method instanceof EditMessageText edit
            && edit.getMessageId() == 101 && edit.getText().equals("Done")));
    }

    @Test
    void aRefusedPlaceholderLeavesTheResultAsItIs() {
        when(sender.send(any())).thenReturn(Mono.error(new TelegramCallException(null, CHAT, 400, "refused", null, null)))
            .thenReturn(Mono.just(Fixtures.message(CHAT_ID, 102, "Done")));

        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progress(placeholder, slow(Response.send(screen("Done")))), typed()))
            .thenAwait(SLOW.plusSeconds(1))
            .verifyComplete();

        verify(sender).send(argThat(method -> text(method).equals("Done")));
        verify(sender, never()).edit(any());
    }

    @Test
    void typingRepeatsUntilTheResult() {
        StepVerifier.withVirtualTime(() -> executor.execute(
                Response.progress(placeholder, Mono.delay(Duration.ofSeconds(9)).thenReturn(Response.empty())),
                typed()))
            .thenAwait(Duration.ofSeconds(20))
            .verifyComplete();

        verify(sender, times(3)).execute(argThat(method -> (Object) method instanceof SendChatAction action
            && action.getAction().equals("typing") && action.getChatId().equals(CHAT)));
    }

    @Test
    void aPrivateConversationShowsNoTyping() {
        var conversation = ConversationState.forCommand(
            Fixtures.wrap(Fixtures.groupEphemeralTapUpdate(1, 900, Fixtures.alice(), "/x")));

        StepVerifier.create(executor.execute(Response.progress(placeholder, Mono.just(Response.empty())), conversation))
            .verifyComplete();

        verify(sender, never()).execute(any());
    }

    @Test
    void aPromptDropsProgress(CapturedOutput output) {
        var conversation = ConversationState.forCommand(Fixtures.commandWrapper("/task"))
            .asking(new AskedParameter("due", 0)).startProgress();

        StepVerifier.create(executor.prompt(Response.progress(placeholder, Mono.just(Response.send(screen("Due?")))),
                conversation))
            .verifyComplete();

        verifyNoInteractions(sender);
        assertThat(output).contains("WARN").contains("Response.progress");
    }

    private static Mono<Response> slow(Response result) {
        return Mono.delay(SLOW).thenReturn(result);
    }

    private static Screen screen(String text) {
        return Screen.of(Text.of(text));
    }

    private static String text(Object method) {
        return method instanceof SendMessage message ? message.getText() : "";
    }

    private static ConversationState typed() {
        return ConversationState.forCommand(Fixtures.commandWrapper("/x"));
    }

    private static ConversationState tap() {
        return ConversationState.forCommand(Fixtures.buttonCommandWrapper("/x"));
    }
}
