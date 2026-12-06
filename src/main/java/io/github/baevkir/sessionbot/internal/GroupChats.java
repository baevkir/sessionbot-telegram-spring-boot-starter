package io.github.baevkir.sessionbot.internal;

import org.telegram.telegrambots.meta.api.objects.message.Message;

/** What a group chat's updates say about whom they are meant for. */
final class GroupChats {

    private GroupChats() {
    }

    static boolean isGroup(String chatType) {
        return "group".equals(chatType) || "supergroup".equals(chatType);
    }

    /** Whether the message replies to a message of this bot, named {@code botUsername}. */
    static boolean repliesToBot(Message message, String botUsername) {
        var repliedTo = message.getReplyToMessage();
        if (botUsername == null || repliedTo == null || repliedTo.getFrom() == null) {
            return false;
        }
        var author = repliedTo.getFrom();
        return Boolean.TRUE.equals(author.getIsBot()) && botUsername.equalsIgnoreCase(author.getUserName());
    }

    /** Whether a group message may be meant for the bot: a command, or a reply to the bot. */
    static boolean addressed(Message message, String botUsername) {
        return message.hasText() && message.getText().startsWith("/") || repliesToBot(message, botUsername);
    }
}
