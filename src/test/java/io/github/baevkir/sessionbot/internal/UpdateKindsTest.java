package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.Update;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static org.assertj.core.api.Assertions.assertThat;

class UpdateKindsTest {

    private final Update message = Fixtures.messageUpdate(1, CHAT_ID, 100, "hi");
    private final Update tap = Fixtures.callbackUpdate(2, CHAT_ID, 100, "/x");
    private final Update inlineTap = Fixtures.inlineTapUpdate(3, "inline-1", "/x");
    private final Update edit = Fixtures.editedMessageUpdate(4, CHAT_ID, 100, "hi!");
    private final Update reaction = Fixtures.reactionUpdate(5, CHAT_ID, 100);
    private final Update inlineQuery = Fixtures.inlineQueryUpdate(6, "milk");
    private final Update stopped = Fixtures.stoppedGenerationUpdate(7, CHAT_ID);

    @Test
    void namesAndPaths() {
        assertKind(message, "message", true);
        assertKind(tap, "callback_query", true);
        assertKind(inlineTap, "callback_query", false);
        assertKind(edit, "edited_message", true);
        assertKind(reaction, "message_reaction", true);
        assertKind(inlineQuery, "inline_query", false);
        assertKind(stopped, "stopped_message_generation", false);
        assertKind(new Update(), "unknown", false);
    }

    @Test
    void chatIdOnEitherPath() {
        assertThat(UpdateKinds.chatId(edit)).isEqualTo(CHAT_ID);
        assertThat(UpdateKinds.chatId(reaction)).isEqualTo(CHAT_ID);
        assertThat(UpdateKinds.chatId(stopped)).isEqualTo(CHAT_ID);
        assertThat(UpdateKinds.chatId(inlineQuery)).isNull();
        assertThat(UpdateKinds.chatId(inlineTap)).isNull();
    }

    @Test
    void actingUser() {
        assertThat(UpdateKinds.from(edit).getUserName()).isEqualTo("tester");
        assertThat(UpdateKinds.from(reaction).getUserName()).isEqualTo("tester");
        assertThat(UpdateKinds.from(inlineQuery).getUserName()).isEqualTo("tester");
        assertThat(UpdateKinds.from(stopped)).isNull();
    }

    private static void assertKind(Update update, String name, boolean inChatQueue) {
        assertThat(UpdateKinds.name(update)).as(name).isEqualTo(name);
        assertThat(UpdateKinds.inChatQueue(update)).as(name).isEqualTo(inChatQueue);
    }
}
