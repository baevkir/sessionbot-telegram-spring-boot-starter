package io.github.baevkir.sessionbot.internal;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What kind an update is, in Telegram's name, and what it names: its chat and its acting user. An update waits in
 * its chat's queue when it may wait its turn there; every other kind, an unknown one included, takes the free path.
 */
@Slf4j
public final class UpdateKinds {

    private static final String UNKNOWN = "unknown";
    private static final String UPDATE_ID = "update_id";
    private static final String MESSAGE = "message";
    private static final String CALLBACK_QUERY = "callback_query";
    private static final List<Kind> KINDS = List.of(
        queued("message", Update::hasMessage, Update::getMessage),
        queued("edited_message", Update::hasEditedMessage, Update::getEditedMessage),
        queued("channel_post", Update::hasChannelPost, Update::getChannelPost),
        queued("edited_channel_post", Update::hasEditedChannelPost, Update::getEditedChannelPost),
        queued("business_message", Update::hasBusinessMessage, Update::getBusinessMessage),
        queued("edited_business_message", Update::hasEditedBusinessMessage, Update::getEditedBuinessMessage),
        queued("guest_message", Update::hasGuestMessage, Update::getGuestMessage),
        new Kind("callback_query", Update::hasCallbackQuery,
            update -> update.getCallbackQuery().getMessage() != null,
            update -> update.getCallbackQuery().getMessage() == null ? null : update.getCallbackQuery().getMessage().getChatId(),
            update -> update.getCallbackQuery().getFrom()),
        new Kind("deleted_business_messages", Update::hasDeletedBusinessMessage, update -> true,
            update -> chatId(update.getDeletedBusinessMessages().getChat()), update -> null),
        new Kind("my_chat_member", Update::hasMyChatMember, update -> true,
            update -> chatId(update.getMyChatMember().getChat()), update -> update.getMyChatMember().getFrom()),
        new Kind("chat_member", Update::hasChatMember, update -> true,
            update -> chatId(update.getChatMember().getChat()), update -> update.getChatMember().getFrom()),
        new Kind("chat_join_request", Update::hasChatJoinRequest, update -> true,
            update -> chatId(update.getChatJoinRequest().getChat()), update -> update.getChatJoinRequest().getUser()),
        new Kind("message_reaction", Update::hasMessageReaction, update -> true,
            update -> chatId(update.getMessageReaction().getChat()), update -> update.getMessageReaction().getUser()),
        new Kind("message_reaction_count", Update::hasMessageReactionCount, update -> true,
            update -> chatId(update.getMessageReactionCount().getChat()), update -> null),
        new Kind("chat_boost", Update::hasChatBoost, update -> true,
            update -> chatId(update.getChatBoost().getChat()), update -> null),
        new Kind("removed_chat_boost", Update::hasRemovedChatBoost, update -> true,
            update -> chatId(update.getRemovedChatBoost().getChat()), update -> null),
        free("inline_query", Update::hasInlineQuery, update -> null, update -> update.getInlineQuery().getFrom()),
        free("chosen_inline_result", Update::hasChosenInlineQuery, update -> null,
            update -> update.getChosenInlineQuery().getFrom()),
        free("shipping_query", Update::hasShippingQuery, update -> null, update -> update.getShippingQuery().getFrom()),
        free("pre_checkout_query", Update::hasPreCheckoutQuery, update -> null,
            update -> update.getPreCheckoutQuery().getFrom()),
        free("poll", Update::hasPoll, update -> null, update -> null),
        free("poll_answer", Update::hasPollAnswer, update -> null, update -> update.getPollAnswer().getUser()),
        free("business_connection", Update::hasBusinessConnection,
            update -> update.getBusinessConnection().getUserChatId(), update -> update.getBusinessConnection().getUser()),
        free("purchased_paid_media", Update::hasPaidMediaPurchased, update -> null,
            update -> update.getPaidMediaPurchased().getUser()),
        free("managed_bot", Update::hasManagedBot, update -> null, update -> update.getManagedBot().getUser()),
        free("subscription", Update::hasSubscription, update -> null, update -> update.getSubscription().getUser()),
        free("stopped_message_generation", Update::hasStoppedMessageGeneration,
            update -> chatId(update.getStoppedMessageGeneration().getChat()), update -> null),
        free("widget_query", Update::hasWidgetQuery,
            update -> chatId(update.getWidgetQuery().getChat()), update -> update.getWidgetQuery().getFrom()),
        free("shared_widget_query", Update::hasSharedWidgetQuery, update -> null,
            update -> update.getSharedWidgetQuery().getFrom()));

    private UpdateKinds() {
    }

    /** Telegram's name of the update's kind, as in {@code allowed_updates}; {@code unknown} when none is set. */
    public static String name(Update update) {
        var kind = kindOf(update);
        return kind == null ? UNKNOWN : kind.name();
    }

    /** Whether the update waits its turn in its chat's queue; else it takes the free path. */
    public static boolean inChatQueue(Update update) {
        var kind = kindOf(update);
        return kind != null && kind.chatQueue().test(update);
    }

    /** The chat the update names, on either path; {@code null} when it names none. */
    public static Long chatId(Update update) {
        var kind = kindOf(update);
        return kind == null ? null : kind.chatId().apply(update);
    }

    /** The user who acted (sent, edited, reacted, paid, …); {@code null} when the update has none. */
    public static User from(Update update) {
        var kind = kindOf(update);
        return kind == null ? null : kind.from().apply(update);
    }

    /**
     * The names, unchanged, after checking that each is an update kind telegrambots knows (one of {@link Update}'s
     * properties); fails naming the first unknown one.
     */
    public static List<String> checkedNames(List<String> names) {
        var known = Arrays.stream(Update.class.getDeclaredFields())
            .map(field -> field.getAnnotation(JsonProperty.class))
            .filter(Objects::nonNull)
            .map(JsonProperty::value)
            .filter(name -> !UPDATE_ID.equals(name))
            .collect(Collectors.toCollection(TreeSet::new));
        names.stream().filter(name -> !known.contains(name)).findFirst().ifPresent(name -> {
            throw new IllegalStateException("sessionbot.telegram.allowed-updates: '" + name
                + "' is no update type Telegram knows; known: " + known);
        });
        var missing = Stream.of(MESSAGE, CALLBACK_QUERY).filter(name -> !names.isEmpty() && !names.contains(name)).toList();
        if (!missing.isEmpty()) {
            log.warn("sessionbot.telegram.allowed-updates {} leaves out {}: Telegram will not send those, so no command, "
                + "text or button tap arrives", names, missing);
        }
        return List.copyOf(names);
    }

    private static Kind kindOf(Update update) {
        return KINDS.stream().filter(kind -> kind.present().test(update)).findFirst().orElse(null);
    }

    private static Kind queued(String name, Predicate<Update> present, Function<Update, Message> message) {
        return new Kind(name, present, update -> true, update -> message.apply(update).getChatId(),
            update -> message.apply(update).getFrom());
    }

    private static Kind free(String name, Predicate<Update> present, Function<Update, Long> chatId,
                             Function<Update, User> from) {
        return new Kind(name, present, update -> false, chatId, from);
    }

    private static Long chatId(Chat chat) {
        return chat == null ? null : chat.getId();
    }

    private record Kind(String name, Predicate<Update> present, Predicate<Update> chatQueue,
                        Function<Update, Long> chatId, Function<Update, User> from) {
    }
}
