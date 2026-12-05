package io.github.baevkir.sessionbot.handler;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMember;
import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMemberUpdated;

import static io.github.baevkir.sessionbot.handler.BotMembership.Change.ADDED;
import static io.github.baevkir.sessionbot.handler.BotMembership.Change.BLOCKED;
import static io.github.baevkir.sessionbot.handler.BotMembership.Change.OTHER;
import static io.github.baevkir.sessionbot.handler.BotMembership.Change.REMOVED;
import static io.github.baevkir.sessionbot.handler.BotMembership.Change.UNBLOCKED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BotMembershipTest {

    @Test
    void inAPrivateChat() {
        assertThat(change("private", "member", "kicked")).isEqualTo(BLOCKED);
        assertThat(change("private", "kicked", "member")).isEqualTo(UNBLOCKED);
    }

    @Test
    void inAGroup() {
        assertThat(change("supergroup", "left", "member")).isEqualTo(ADDED);
        assertThat(change("supergroup", "left", "administrator")).isEqualTo(ADDED);
        assertThat(change("group", "kicked", "member")).isEqualTo(ADDED);
        assertThat(change("supergroup", "member", "left")).isEqualTo(REMOVED);
        assertThat(change("supergroup", "administrator", "kicked")).isEqualTo(REMOVED);
        assertThat(change("supergroup", "member", "administrator")).isEqualTo(OTHER);
    }

    @Test
    void inAChannel() {
        assertThat(change("channel", "left", "administrator")).isEqualTo(ADDED);
    }

    @Test
    void theUpdateIsKept() {
        var update = update("private", "member", "kicked");

        assertThat(BotMembership.of(update).update()).isSameAs(update);
    }

    private static BotMembership.Change change(String chatType, String before, String after) {
        return BotMembership.of(update(chatType, before, after)).change();
    }

    private static ChatMemberUpdated update(String chatType, String before, String after) {
        return ChatMemberUpdated.builder()
            .chat(Chat.builder().id(Fixtures.CHAT_ID).type(chatType).build())
            .from(Fixtures.user("tester"))
            .date(0)
            .oldChatMember(member(before))
            .newChatMember(member(after))
            .build();
    }

    private static ChatMember member(String status) {
        var member = mock(ChatMember.class);
        when(member.getStatus()).thenReturn(status);
        return member;
    }
}
