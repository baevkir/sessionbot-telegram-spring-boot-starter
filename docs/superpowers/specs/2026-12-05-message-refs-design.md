# Sending on telegrambots' send result and message references (#89)

Date: 2026-12-05 · Status: approach B chosen by the owner; the rest are the implementer's calls, those settled after
the builder check marked "(implementer's call)"; moving the real-bot check to #80 is the owner's · Milestone 0.6.0

## Intent and why

telegrambots 10.3–10.4 broke two assumptions the starter's sending logic rests on.

1. **A send no longer always gives a message.** `TelegramClient.executeWithResult` returns a
   `SendMessageResult`: either a `Message`, or a callback-only success with no message (an ephemeral reply to a
   tap).
2. **A message is no longer always `(chatId, messageId)`.** There are three other kinds:
   - an ephemeral message is `(chatId, receiverUserId, ephemeralMessageId)`, edited and deleted with
     `EditEphemeralMessage*` / `DeleteEphemeralMessage`;
   - a message sent through inline mode is an `inlineMessageId`;
   - a business message also needs its `businessConnectionId`.

The starter speaks only `Message` results and `(chatId, Integer messageId)`. The visible symptom: `Response.onCard` on
an ephemeral card fails its edit and falls back to a send that the whole group sees.

The owner wants the logic redesigned on the new model first, so that later features build on it without another
rewrite: #80 (Telegram's ephemeral messages), #68 (media screens) and inline mode.

## Goals

- **Two starter concepts:**
  - `SentMessage`: what a send gave, a message or a callback-only success;
  - `MessageRef`: a reference to any kind of message, which knows how that message is edited and deleted.
- **The sending path speaks both.** That means `MessageExecutor`, `MessageSender`, `ScreenSender`, `Response`, the
  self-deleting messages (`SelfDeletingMessages`), `CommandContext`, and the clean-up after a command.
- **`onCard` works on a card of any kind** and never leaks an ephemeral card's content to the whole chat.

## Non-goals

- **Wrappers for Telegram's ephemeral messages (#80).** For example "show to one user" or "reply only to the
  tapper". The executor can send them after this change, but there is no `Response` step for them yet.
- **Media screens (#68) and first-class inline mode.**
- **Deprecating the existing `(chatId, messageId)` and `Message`-returning methods.** That is for the API review
  before 1.0 (#78).

## Anti-goals

- **A bot that behaves differently on upgrade for the kinds it uses today:** chat messages, the self-deleting
  messages, cards.
- **Content meant for one person reaching a whole chat** through any fallback.

## Approaches

- **A. A patch.** The public API stays; `onCard` learns about ephemeral and inline cards. Each later feature would
  patch the same places again.
- **B. Rebuild around `SentMessage` and `MessageRef` (chosen).** The existing signatures stay and delegate, so this is
  additive.
- **C. Hand the app telegrambots' raw types** (`SendMessageResult`, the ephemeral methods) with no starter concepts.
  Least code, but it goes against "a wrapper where it helps".

## Design

### `MessageRef` (package `io.github.baevkir.sessionbot`)

```java
public sealed interface MessageRef permits MessageRef.Chat, MessageRef.Ephemeral, MessageRef.Inline {
    static MessageRef of(MaybeInaccessibleMessage message);
    static MessageRef chat(String chatId, int messageId);
    static MessageRef ephemeral(String chatId, long receiverUserId, int ephemeralMessageId);
    static MessageRef inline(String inlineMessageId);

    BotApiMethod<? extends Serializable> editText(String text, String parseMode, InlineKeyboardMarkup keyboard);
    BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard);   // null removes it
    Optional<BotApiMethod<Boolean>> delete();                                           // empty for an inline message

    record Chat(String chatId, int messageId, String businessConnectionId) implements MessageRef { }
    record Ephemeral(String chatId, long receiverUserId, int ephemeralMessageId) implements MessageRef { }
    record Inline(String inlineMessageId) implements MessageRef { }
}
```

- `of(message)` reads each kind as follows:
  - a `Message` with an `ephemeralMessageId` or a `receiverUser` is `Ephemeral`. It needs both, so `of` fails
    rather than guess a public `Chat` ref for a message meant for one person (fail closed; implementer's call);
  - any other `Message` is `Chat`, keeping its `businessConnectionId` when it has one;
  - an `InaccessibleMessage` is `Chat`.
- Each kind builds its own telegrambots method:
  - `Chat`: `EditMessageText`, `EditMessageReplyMarkup`, `DeleteMessage`, each with `chatId` and `messageId`. With
    a `businessConnectionId`, the edits carry it, and the delete is `DeleteBusinessMessages(businessConnectionId,
    [messageId])`, since `DeleteMessage` has no such field (implementer's call);
  - `Ephemeral`: `EditEphemeralMessageText`, `EditEphemeralMessageReplyMarkup`, `DeleteEphemeralMessage`;
  - `Inline`: `EditMessageText` and `EditMessageReplyMarkup` with `inlineMessageId`. There is no delete: Telegram
    cannot delete an inline message.
- These are plain values with structural equality, so they can be stored (a card remembered per chat) and compared
  in tests.
- **Ephemeral ids can be reused.** Telegram may reuse an ephemeral id once its message is deleted or expires, so a
  long-kept `Ephemeral` ref, or a long self-delete timer on one, could reach a newer message for the same person.
  This is accepted and said in `Ephemeral`'s javadoc: the harm is a lost message for that person, never a leak
  (implementer's call).

### `SentMessage` (package `io.github.baevkir.sessionbot`)

A final class:
- `static SentMessage of(SendMessageResult)` and `static SentMessage of(Message)`;
- `boolean callbackOnly()`;
- `Optional<Message> message()`;
- `Optional<MessageRef> ref()`, which is `MessageRef.of(message)`. A callback-only result has no message and no
  ref.

### Sending

- **`MessageExecutor`** gets `default SentMessage sendOrThrow(PartialBotApiMethod<Message> method) throws
  TelegramApiException`. By default it is `SentMessage.of(executeOrThrow(method))`.
  - `TelegramClientMessageExecutor` overrides it. A callback-only `CallbackReplyMethod` (any of them, a
    `SendMessage` included) goes through `executeWithResult`. Multipart sends already do (#83). Everything else
    goes through `execute`.
  - `executeOrThrow` keeps refusing a callback-only send before it is sent: it has no `Message` to return.
- **`MessageSender`** gets two methods:
  - `default Mono<SentMessage> sendWithResult(PartialBotApiMethod<Message> method)`. By default it is
    `send(method).map(SentMessage::of)`; `ExecutorMessageSender` uses `sendOrThrow`.
  - `default Mono<Void> delete(MessageRef ref)`. It deletes with the ref's own method, and a message already gone
    completes, as today. For an inline ref it completes without a call. `ExecutorMessageSender` keeps
    classifying the answer as it does for `delete(chatId, messageId)`.

  Edits keep going through the existing `edit(PartialBotApiMethod)`, with `ref.editText(…)` /
  `ref.editKeyboard(…)`.
- **What a command returns** is sent the same way (implementer's call). `TelegramUpdateHandler` sends a returned
  send method through `sendOrThrow`, so a command, renderer or handler can return a callback-only or ephemeral
  send.
  - A prompt still records its question message when the result has one. `ConversationState` keeps `Message`s.
  - A callback-only result records nothing.
- **Tap answers.** Telegram says a callback-only reply's query must still be answered. So `CallbackAnswers`'
  automatic answer stays, and such a reply claims nothing.
- **`CommandContext`** gets `default Optional<MessageRef> getCallbackMessageRef()` and
  `getOpeningCallbackMessageRef()`.
  - It is the ref of the tapped message, or `Inline(inlineMessageId)` for a tap on an inline message (which has no
    message).
  - For a tapped ephemeral message that names no receiver (a reply only the tapper sees), the receiver is the
    tapper (implementer's call).

### Showing screens

- **`ScreenSender`** gets two methods, each emitting the ref the screen ended up in: the same card after an edit,
  the new message after a fallback.
  - `Mono<MessageRef> show(MessageRef card, Screen screen, User viewer)`;
  - `Mono<MessageRef> showOnCard(CommandContext context, Screen screen)`, which is `show` on
    `getOpeningCallbackMessageRef()`, else a send to the chat.

  The existing `onCard` / `show(chatId, messageId, …)` delegate to these and keep their `Mono<Message>` results.
  `onCard` emits:
  - after an edit, the card as the context holds it;
  - after a fallback, the new message;
  - after editing an inline card, nothing, since there is no message (implementer's call).
- **An inaccessible card is sent anew, as today.** `showOnCard` edits only a card the context holds as a
  `Message`; the first anti-goal settles this. Its `Chat` ref still serves deletes and the close button, as today.
- **Inline cards reach `ScreenSender` only from an `UpdateHandler`.** A tap on an inline message takes the free
  path, and only `UpdateHandler`s get it. `Screen` / `Response` results stay with commands and actions (#84), so
  `Response.OnCard` / `DeleteCard` never meet an inline tap.
- **Fallback per kind** when an edit fails with `MessageUnavailableException`:
  - `Chat`: send a new message to the chat (today's rule);
  - `Ephemeral`: send a new ephemeral message to the same receiver (`EphemeralMessageParameters.receiverUserId`).
    It never sends a public one;
  - `Inline`: no chat to send to, so the failure is logged and the `Mono` fails.
- **`Response`** gets two steps, kept as public records:
  - `Show(MessageRef card, Screen screen)`, built by `Response.edit(MessageRef, Screen)`;
  - `Remove(List<MessageRef> messages)`, built by `Response.delete(MessageRef...)`.

  The existing `Edit(int, Screen)` and `Delete(List<Integer>)` run as `Show` / `Remove` on `MessageRef.chat(context
  chat, id)`. `OnCard` and `DeleteCard` use `getOpeningCallbackMessageRef()`.
- **A delete Telegram refuses** (a message over 48 hours old) removes the keyboard instead, with the ref's
  `editKeyboard(null)`. For an inline message, which cannot be deleted, removing the keyboard is the only thing a
  delete does.

### Self-deleting messages and the clean-up

- **`DeletionTimers`** keys its pending deletes by `MessageRef`.
  - `schedule(MessageRef, Duration)`, `cancel(MessageRef)` and `close(MessageRef, InlineKeyboardMarkup)` replace
    the `(chatId, messageId)` versions. The class is internal.
  - So a close tap on a message of any kind deletes it with the right method.
- **`TimedSelfDeletingMessages`** sends with `sendWithResult` and schedules by the result's ref. Its public interface
  `SelfDeletingMessages` does not change.
- **`DispatcherBotCommand`'s clean-up** deletes the question and answer messages through `MessageRef.of(message)`.
  An ephemeral prompt is deleted with `DeleteEphemeralMessage`.

## Compatibility

- **API.** Only additions: `MessageRef`, `SentMessage`, `MessageExecutor.sendOrThrow`,
  `MessageSender.sendWithResult` and `delete(MessageRef)`, `ScreenSender.show(MessageRef, …)` and `showOnCard`,
  `Response.edit(MessageRef, …)` and `delete(MessageRef...)` with their steps, `CommandContext`'s two ref accessors.
  Every existing signature stays.
- **Behaviour.** For chat messages, self-deleting messages and today's cards it is unchanged. `onCard` on an
  ephemeral card now edits it, instead of failing and sending a public message. On an inline message's card it now
  edits it, instead of having no card.
- **Custom implementations.** An app's own `MessageExecutor` or `MessageSender` keeps compiling: the new methods are
  defaults built on the old ones.

## Left to the builder

- Internal class names, and how `ResponseExecutor` and `MessageScreenSender` share the per-kind fallback.
- The order of the plan's tasks.
- **Telegram's error descriptions for the ephemeral methods**, which `TelegramCallClassifier` reads. They are
  unknown until a real bot sees them. Classify like the chat methods' errors ("message to edit not found", "message
  can't be deleted").
- **No real-bot check in this plan** (owner's decision). The check needs a group, so it moves to #80, which comes
  after group chats (#90). Until then the ephemeral kind rests on telegrambots' model and fails closed. The check
  will confirm three things:
  - what a tap on an ephemeral message carries (`ephemeral_message_id`, `receiver_user`);
  - the ephemeral methods' error descriptions;
  - whether a callback-only reply still goes through after the `callback-answer-timeout`'s automatic answer.
