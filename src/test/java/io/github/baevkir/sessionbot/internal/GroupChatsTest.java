package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GroupChatsTest {

    @Test
    void groupsAreGroupAndSupergroup() {
        assertThat(GroupChats.isGroup("group")).isTrue();
        assertThat(GroupChats.isGroup("supergroup")).isTrue();
        assertThat(GroupChats.isGroup("private")).isFalse();
        assertThat(GroupChats.isGroup("channel")).isFalse();
        assertThat(GroupChats.isGroup(null)).isFalse();
    }

    @Test
    void aReplyToTheBotMatchesItsUsernameInAnyCase() {
        var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();
        reply.getReplyToMessage().getFrom().setUserName("testbot");

        assertThat(GroupChats.repliesToBot(reply, "TestBot")).isTrue();
    }

    @Test
    void aReplyToAHumanNamedLikeTheBotIsNoReplyToIt() {
        var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();
        reply.getReplyToMessage().getFrom().setIsBot(false);

        assertThat(GroupChats.repliesToBot(reply, "TestBot")).isFalse();
    }

    @Test
    void withoutABotUsernameNothingRepliesToTheBot() {
        var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();

        assertThat(GroupChats.repliesToBot(reply, null)).isFalse();
    }

    @Test
    void aMessageThatRepliesToNothingIsNoReplyToTheBot() {
        assertThat(GroupChats.repliesToBot(Fixtures.groupMessage(100, Fixtures.alice(), "hi"), "TestBot")).isFalse();
    }

    @Test
    void commandsAndRepliesToTheBotAreAddressed() {
        assertThat(GroupChats.addressed(Fixtures.groupMessage(100, Fixtures.alice(), "/order"), "TestBot")).isTrue();
        assertThat(GroupChats.addressed(Fixtures.groupMessage(100, Fixtures.alice(), "lol"), "TestBot")).isFalse();
        assertThat(GroupChats.addressed(
            Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "hi", 600).getMessage(), "TestBot")).isTrue();
    }

    @Test
    void aMessageWithoutTextIsAddressedOnlyAsAReply() {
        assertThat(GroupChats.addressed(Fixtures.groupMessage(100, Fixtures.alice(), null), "TestBot")).isFalse();
    }
}
