package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import org.telegram.telegrambots.meta.api.objects.User;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** One chat's conversations, one per member. A chat's updates are folded one at a time, so it takes no locks. */
final class ChatConversations {

    private final Clock clock;
    private final Duration idleTtl;
    private final Map<Long, Entry> conversations = new HashMap<>();

    ChatConversations(Clock clock, Duration idleTtl) {
        this.clock = clock;
        this.idleTtl = idleTtl;
    }

    /** The member's latest conversation, or an empty one. */
    ConversationState of(User member) {
        var entry = conversations.get(keyOf(member));
        return entry == null ? ConversationState.empty() : entry.conversation();
    }

    /** Stores the member's conversation; the member was active now. */
    void put(User member, ConversationState conversation) {
        conversations.put(keyOf(member), new Entry(conversation, clock.instant()));
    }

    void remove(User member) {
        conversations.remove(keyOf(member));
    }

    /** The open conversation, of any member, that asked {@code prompt}. */
    Optional<ConversationState> askedBy(MessageRef prompt) {
        return conversations.values().stream()
            .map(Entry::conversation)
            .filter(conversation -> conversation.isOpen() && conversation.asked(prompt))
            .findFirst();
    }

    /** Drops every conversation whose member was idle longer than the TTL, and returns the open ones among them. */
    List<ConversationState> expire() {
        var cutoff = clock.instant().minus(idleTtl);
        var expired = new ArrayList<ConversationState>();
        var entries = conversations.values().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (entry.lastActive().isBefore(cutoff)) {
                entries.remove();
                if (entry.conversation().isOpen()) {
                    expired.add(entry.conversation());
                }
            }
        }
        return expired;
    }

    List<ConversationState> open() {
        return conversations.values().stream()
            .map(Entry::conversation)
            .filter(ConversationState::isOpen)
            .toList();
    }

    private static Long keyOf(User member) {
        return member == null ? null : member.getId();
    }

    private record Entry(ConversationState conversation, Instant lastActive) {
    }
}
