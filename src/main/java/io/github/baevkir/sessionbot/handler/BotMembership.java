package io.github.baevkir.sessionbot.handler;

import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMemberUpdated;
import org.telegram.telegrambots.meta.api.objects.chatmember.MemberStatus;

/** A change of the bot's own membership, read from {@code my_chat_member}; {@code update} says the rest. */
public record BotMembership(Change change, ChatMemberUpdated update) {

    private static final String PRIVATE_CHAT = "private";

    public static BotMembership of(ChatMemberUpdated update) {
        return new BotMembership(changeOf(update), update);
    }

    private static Change changeOf(ChatMemberUpdated update) {
        var before = update.getOldChatMember().getStatus();
        var after = update.getNewChatMember().getStatus();
        if (PRIVATE_CHAT.equals(update.getChat().getType())) {
            if (MemberStatus.KICKED.equals(after) && !MemberStatus.KICKED.equals(before)) {
                return Change.BLOCKED;
            }
            if (MemberStatus.KICKED.equals(before) && !MemberStatus.KICKED.equals(after)) {
                return Change.UNBLOCKED;
            }
            return Change.OTHER;
        }
        if (!present(before) && present(after)) {
            return Change.ADDED;
        }
        if (present(before) && !present(after)) {
            return Change.REMOVED;
        }
        return Change.OTHER;
    }

    private static boolean present(String status) {
        return !MemberStatus.LEFT.equals(status) && !MemberStatus.KICKED.equals(status);
    }

    /** In a private chat the bot is blocked or unblocked; in a group or channel it is added or removed. */
    public enum Change { BLOCKED, UNBLOCKED, ADDED, REMOVED, OTHER }
}
