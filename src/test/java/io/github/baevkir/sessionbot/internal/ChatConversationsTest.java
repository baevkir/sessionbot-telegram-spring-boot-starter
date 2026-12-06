package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.fixtures.AdjustableClock;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.User;

import java.time.Duration;
import java.time.Instant;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.GROUP_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.bob;
import static org.assertj.core.api.Assertions.assertThat;

class ChatConversationsTest {

    private final AdjustableClock clock = new AdjustableClock(Instant.parse("2026-12-06T10:00:00Z"));
    private final ChatConversations conversations = new ChatConversations(clock, Duration.ofMinutes(30));

    @Test
    void aMemberWithoutAConversationGetsAnEmptyOne() {
        var conversation = conversations.of(bob());

        assertThat(conversation.getCommand()).isNull();
        assertThat(conversation.isOpen()).isFalse();
    }

    @Test
    void eachMemberHasTheirOwnConversation() {
        var alices = open(alice(), 100, 500);
        var bobs = open(bob(), 101, 501);
        conversations.put(alice(), alices);
        conversations.put(bob(), bobs);

        assertThat(conversations.of(alice())).isSameAs(alices);
        assertThat(conversations.of(bob())).isSameAs(bobs);
    }

    @Test
    void aRemovedConversationIsGone() {
        conversations.put(alice(), open(alice(), 100, 500));

        conversations.remove(alice());

        assertThat(conversations.of(alice()).hasCommand()).isFalse();
    }

    @Test
    void aPromptIsTracedToTheOpenConversationThatAsked() {
        var alices = open(alice(), 100, 500);
        conversations.put(alice(), alices);
        conversations.put(bob(), open(bob(), 101, 501));

        assertThat(conversations.askedBy(prompt(500))).containsSame(alices);
        assertThat(conversations.askedBy(prompt(777))).isEmpty();

        alices.close();

        assertThat(conversations.askedBy(prompt(500))).isEmpty();
    }

    @Test
    void aConversationIdleLongerThanTheTtlExpires() {
        var alices = open(alice(), 100, 500);
        conversations.put(alice(), alices);
        clock.advance(Duration.ofMinutes(31));
        conversations.put(bob(), open(bob(), 101, 501));

        assertThat(conversations.expire()).containsExactly(alices);
        assertThat(conversations.of(alice()).isOpen()).isFalse();
        assertThat(conversations.of(bob()).isOpen()).isTrue();
    }

    @Test
    void aConversationActiveWithinTheTtlStays() {
        conversations.put(alice(), open(alice(), 100, 500));
        clock.advance(Duration.ofMinutes(30));

        assertThat(conversations.expire()).isEmpty();
        assertThat(conversations.of(alice()).isOpen()).isTrue();
    }

    @Test
    void openListsOnlyOpenCommandConversations() {
        var alices = open(alice(), 100, 500);
        conversations.put(alice(), alices);
        conversations.put(bob(), ConversationState.forBareUpdate(
            Fixtures.wrap(Fixtures.groupMessageUpdate(2, 101, bob(), "hello"))));
        var carol = Fixtures.user(9L, "carol");
        conversations.put(carol, open(carol, 102, 502).close());

        assertThat(conversations.open()).containsExactly(alices);
    }

    private static ConversationState open(User member, int messageId, int promptId) {
        var command = Fixtures.wrap(Fixtures.groupMessageUpdate(1, messageId, member, "/order?buy"));
        return ConversationState.forCommand(command)
            .startProgress()
            .addQuestionMessage(Fixtures.groupMessage(promptId, Fixtures.bot(), "product?"));
    }

    private static MessageRef prompt(int messageId) {
        return MessageRef.chat(String.valueOf(GROUP_ID), messageId);
    }
}
