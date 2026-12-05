# Any update type reachable (#84)

Date: 2026-12-05 · Status: approach A chosen by the owner; the authorization rule is the owner's; the rest are the
implementer's calls · Milestone 0.5.0

## Intent and why

The starter is built on telegrambots and must keep every capability of it reachable: directly, or through a
wrapper where a wrapper helps a conversational bot (owner's rule). Updates are the first gap. telegrambots 10.4
models about 30 kinds of update; the starter handles two, `message` and `callback_query`. `SinkInboundUpdateBus`
drops every other kind on arrival with a WARN, so an app cannot see an edit, a reaction, an inline query, a payment
or that a user blocked the bot. Telegram also never sends three kinds (`chat_member`, `message_reaction`,
`message_reaction_count`) unless the bot asks, and the starter registers the bot with telegrambots'
`DefaultGetUpdatesGenerator`, which cannot be configured.

## Goals

- Every update kind reaches the app through one handler interface, `UpdateHandler`.
- One first-class wrapper now: the bot's own membership (`my_chat_member`): blocked or unblocked by a user, added
  to or removed from a group. A bot that sends digests and reminders on its own needs it to stop writing to
  people who blocked it before a send fails.
- The app chooses what Telegram sends (`allowed_updates`), and can replace how `GetUpdates` is built.

## Non-goals

- First-class wrappers for inline mode, payments, reactions, edits, polls, boosts, business accounts, widgets: they
  are reachable through `UpdateHandler`; a wrapper comes when a real bot needs one.
- `Screen` / `Response` results from bare handlers (`UpdateHandler` included): they stay with commands and actions.
  `ScreenSender` works from any handler.
- Webhook (#81), several bots per application (#82), Telegram's ephemeral messages (#80), a local Bot API server URL.

## Anti-goals

- An edit, a reaction or a membership change that alters an open conversation, e.g. read as the answer to a
  prompt.
- An existing bot that handles today's updates differently after upgrading.
- A reply such as "You are not allowed to use this bot" to a stranger's reaction, edit or inline query.

## Approaches

- **A. One `UpdateHandler` interface for everything the starter does not handle itself (chosen).** Chat-bound
  kinds keep the chat's order; kinds without a chat run on their own path. Small public API, everything reachable.
- **B. One interface per kind** (`InlineQueryHandler`, `EditedMessageHandler`, …): over 20 public types to keep
  stable after 1.0, most with no user yet.
- **C. Every update as a Spring event** (`@EventListener`): idiomatic, but a listener cannot answer by returning
  methods as every other handler does, and ordering and threads become implicit.

## Design

### Two paths: the chat's queue and the free path

The path is chosen by whether the update may wait its turn in its chat's queue, not by whether it names a chat.

- **The chat's queue** (in order with the chat's other updates, as messages today): `message`, `callback_query`
  with its message, `edited_message`, `channel_post`, `edited_channel_post`, `business_message`,
  `edited_business_message`, `deleted_business_messages`, `guest_message`, `my_chat_member`, `chat_member`,
  `chat_join_request`, `message_reaction`, `message_reaction_count`, `chat_boost`, `removed_chat_boost`.
- **The free path** (concurrently, never behind a running dispatch): `inline_query`, `chosen_inline_result`,
  `callback_query` on an inline message (no message), `shipping_query`, `pre_checkout_query` (Telegram waits
  10 seconds for its answer), `poll`, `poll_answer`, `business_connection`, `purchased_paid_media`, `managed_bot`,
  `subscription`, `stopped_message_generation` (it must not wait behind the dispatch whose generation it stops),
  `widget_query`, `shared_widget_query`, and any kind telegrambots adds later.
- `UpdateWrapper.getChatId()` resolves the chat of every update that names one, on either path, and returns `null`
  otherwise (today it throws, for kinds that never reached an app). `getFrom()` resolves the acting user of every
  kind that has one (the editor, the reactor, the member who changed the bot's status, the payer, …), `null`
  otherwise.

### Intake: only wanted updates enter

A kind other than `message` and `callback_query` that no handler wants is dropped at DEBUG before it reaches the
bus: no `UpdateHandler` supports it, and for `my_chat_member` there is no `BotMembershipHandler` either.
`CommandsSessionBot.consume` asks the update handler whether the update is wanted. So such an update opens no chat
stream and takes no `max-concurrent-chats` slot. Without this, an existing bot in busy groups would fill the slots
with edits and channel posts after upgrading, and its private conversations would wait.

### The bus

- `SinkInboundUpdateBus.updates()` groups every chat-queue update by chat, as it does messages and taps today.
  `CommandsSessionBot.consume` routes: `emit` gets only chat-queue updates; two new default methods on
  `InboundUpdateBus`, `emitFree(Update)` (a no-op) and `Flux<UpdateWrapper> freeUpdates()` (empty), carry the
  free-path ones. An app's own bus keeps compiling and sees no free-path update until it implements both (changed
  after the review: routing inside `emit` would have handed a chatless update to a bus that groups by chat).
- `CommandsSessionBot` subscribes to `freeUpdates()` next to `updates()`: concurrently, at most
  `max-concurrent-chats` at once, each handled on `boundedElastic`, its results executed as the other bare
  handlers' are.

### Dispatch

- **New chat-queue kinds** (all except `message` and `callback_query`) never fold into the chat's conversation,
  as the close tap today: they are dispatched in the chat's queue, in order, and the conversation stays as it was.
  `my_chat_member` goes to the `BotMembershipHandler`s (below); everything else to the `UpdateHandler`s.
- **Messages and taps** keep today's path. A bare message that no contact, document or photo handler takes, and
  that is not text (a sticker, a location, a voice note, a service message), goes to the `UpdateHandler`s before
  today's `/help` fallback; with none supporting it, `/help` as today. Text stays with the reply handlers, text
  handlers and router. Inside a command's conversation a message still folds into it, as today.
- **Free-path updates** go to the `UpdateHandler`s.
- **A tap on an inline message** is answered like every tap: automatically once handled, or at
  `callback-answer-timeout`, unless the handler returns its own `AnswerCallbackQuery` for it (the same claim as in
  a chat). Only `UpdateHandler`s get it: commands and actions on inline messages are a non-goal, since there is no
  chat for a conversation.
- With no handler supporting an update, it is dropped with a DEBUG log (today: a WARN).

### `UpdateHandler` (package `handler`)

```java
public interface UpdateHandler {
    boolean supports(Update update);
    Publisher<? extends PartialBotApiMethod<?>> handle(CommandContext context, Update update);

    /** Whether the AuthInterceptor must admit the update's sender first; false for strangers by nature. */
    default boolean requiresAuthorization(Update update) {
        return true;
    }
}
```

- The first bean (in bean order) whose `supports` matches handles the update, as for the other bare handlers.
- `context` is a bare context of the update (`CommandContext.of(update)`): `getChatId()` is the update's chat or
  `null`, `getUser()` the acting user or `null`.
- The `AuthInterceptor` admits the acting user first when the update has one, unless the handler's
  `requiresAuthorization(update)` says not to (owner's decision: safe by default, and a handler of join requests,
  new members, payments or inline queries says explicitly that it serves strangers). A message an `UpdateHandler`
  takes (a sticker, a location) is treated as the other bare messages: a refusal gets the unauthorized reply. Any other kind is dropped with a DEBUG log on a refusal, with no reply. An update without
  a user (a channel post, a reaction count, a boost) is not checked; the handler decides.
- An error goes to the error handlers, as for the other bare handlers; when the update names no chat, a reply that
  needs one cannot be sent and is only logged.

### `BotMembershipHandler` (package `handler`): the first-class wrapper

```java
public interface BotMembershipHandler {
    Publisher<? extends PartialBotApiMethod<?>> changed(CommandContext context, BotMembership change);
}

public record BotMembership(Change change, ChatMemberUpdated update) {
    public enum Change { BLOCKED, UNBLOCKED, ADDED, REMOVED, OTHER }
}
```

- Read from `my_chat_member`: in a private chat, the bot becoming `kicked` is `BLOCKED` and leaving `kicked`
  `UNBLOCKED`; in a group, channel or supergroup, becoming a member or administrator from `left` / `kicked` is
  `ADDED`, becoming `left` / `kicked` is `REMOVED`; anything else (a promotion, a restriction) `OTHER`.
  `update()` is telegrambots' object, for anything the change does not say.
- Every `BotMembershipHandler` bean gets the change (it is a fact, not a request), in bean order.
- Not gated by the `AuthInterceptor`: the change is about the bot itself and nothing is answered to the user; a bot
  added to a group by a stranger may want to leave it.
- With no `BotMembershipHandler`, `my_chat_member` goes to the `UpdateHandler`s like any other kind.

### What Telegram sends

- Property `sessionbot.telegram.allowed-updates` (a list of Telegram's update names, e.g. `message`,
  `callback_query`, `chat_member`, `message_reaction`). Unset: an empty list, as today, which Telegram reads as
  everything except `chat_member`, `message_reaction` and `message_reaction_count`. A name Telegram does not know
  fails startup.
- Bean of the starter's own interface `GetUpdatesFactory` (`GetUpdates create(int lastUpdateId)`,
  `@ConditionalOnMissingBean`), built from the property, telegrambots' limit (100) and timeout (50 s).
  `BotRegistration` registers the bot with it. An app replaces it by declaring its own; the property then does not
  apply. (Changed after the review from a `java.util.function.Function` bean, which Spring Cloud Function would
  take for one of the app's functions.) A non-empty list without `message` or `callback_query` logs a warning.

## Compatibility

- Additive API: `UpdateHandler`, `BotMembershipHandler`, `BotMembership`, `InboundUpdateBus.emitFree()` and
  `freeUpdates()` (default methods), `GetUpdatesFactory`, the property.
- Behaviour of today's updates is unchanged, except that a bare non-text message nobody handles reaches the
  `UpdateHandler`s before `/help`, and updates no handler takes are dropped at DEBUG instead of WARN.
- `UpdateWrapper.getChatId()` returns `null` instead of throwing, only for kinds that never reached an app.
- An app with its own `InboundUpdateBus` sees no free-path update until it implements `emitFree()` and
  `freeUpdates()`; the CHANGELOG says so.

## Left to the builder

The names of internal classes, how the chat and user of each kind are read, the exact log wording, and how the
README presents the two handlers (a section "Every other update" after "Bare updates").
