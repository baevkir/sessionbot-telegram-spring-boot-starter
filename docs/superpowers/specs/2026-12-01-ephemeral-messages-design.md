# Ephemeral messages: a message that deletes itself, and a close button

Date: 2026-12-01
Status: approved
Issue: #25 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive, no breaking change)

## Problem

A bot often sends a message that should not stay in the chat: a short confirmation, an error
notice, a detail card the person reads and dismisses. family-iot does this with its own `Popups`
class in three shapes: `reply` (23 calls; deleted after a minute), `detail` (a card with a close
button; deleted after five minutes) and `ephemeral` (one call; a five-second notice). It keeps a map
of pending deletes and registers a hidden `/pclose` command for the close button, with the caption
hard-coded in Ukrainian.

Because the close button is a command, tapping it starts a fresh conversation: someone who closes
a card in the middle of a multi-step command loses that command.

## Goal

A bean that sends a message which deletes itself after a time-to-live (TTL), optionally with a
close button. Tapping the button deletes the message at once and cancels its timer, and it never
touches the chat's open conversation.

## Non-goals

- Timers do not survive a restart. They live in memory; a restart loses pending deletes and those
  messages stay until someone closes them. The close button keeps working after a restart, since it
  carries everything it needs.
- No default TTLs or configuration properties: the caller passes the TTL.
- No per-person language for the close caption (see "The close button").
- The close tap runs no `AuthInterceptor`, guards or handlers, and is not answered with
  `answerCallbackQuery`; a close Telegram refuses removes the button rather than explaining why.

## Approaches

What a tap on the close button does:

- **A. A hidden command, as family-iot does.** The simplest: it reuses dispatch. But a command
  update starts a fresh conversation, so closing a card mid-command abandons the command, and the
  starter reserves a command id, as it already does with `help`.
- **B. Handled before conversations (chosen).** The update handler recognises the close tap before
  it folds the update into the chat's conversation, deletes the message, and leaves the
  conversation as it was. A deeper change in the update handler; the starter reserves one callback
  data value instead of a command id. No `AuthInterceptor`: the tap only deletes a message the
  person can already see.

What a close tap does when Telegram refuses the delete (a message over 48 hours old):

- **Nothing, documented.** The cheapest, but the button stays dead and people keep tapping it.
- **Remove the close button (chosen).** The card stays, without a button that does nothing; its
  other buttons are kept. One `editMessageReplyMarkup`, no new label.
- **A toast through `answerCallbackQuery`** explaining why. Clear, but the dead button stays, it
  needs a second label, and the tap was meant to go unanswered.

## API

### `EphemeralMessages` (package `io.github.baevkir.sessionbot`)

An interface, like `MessageSender`, so an app can mock or replace it.

```java
public interface EphemeralMessages {

    /** Sends a message that deletes itself after ttl. */
    Mono<Message> send(PartialBotApiMethod<Message> method, Duration ttl);

    /** Sends a text message with a close row under its keyboard; it deletes itself after ttl. */
    Mono<Message> sendClosable(SendMessage message, Duration ttl);

    /** A one-button row that deletes the message it sits on; for any inline keyboard, with or without a TTL. */
    InlineKeyboardRow closeRow();
}
```

- `send` sends through `MessageSender.send` and, once Telegram answers, schedules the delete. The
  `Mono` emits the sent `Message` and completes without waiting for the delete. A failed send fails
  the `Mono` exactly as `MessageSender.send` does, and nothing is scheduled. Like every
  `MessageSender` `Mono`, it is cold.
- `sendClosable` adds `closeRow()` as the last row of the message's inline keyboard, or as its only
  row when it has none, and then behaves as `send`. It sets the reply markup on the given
  `SendMessage` (the DTO has no copy builder); a message whose reply markup is not an inline
  keyboard (a reply keyboard, `ForceReply`) cannot carry the row, and the `Mono` fails with
  `IllegalArgumentException`.
- `ttl` must be positive. A `null`, zero or negative `ttl` throws `IllegalArgumentException` at the
  call, as a programmer error.
- A command method may return `send(...)` or `sendClosable(...)`: the `Message` it emits is skipped
  like any other non-method result.

A TTL over 48 hours is not rejected, but Telegram refuses to delete a message that old; the
refusal is logged by `MessageSender` and the message stays (its close button still removes itself,
see "When Telegram refuses the delete").

### The close button

`closeRow()` is one inline button:

- caption: a new `BotLabels` label `button.close` (accessor `closeButton()`, not `close()`, which
  Spring would infer as the bean's destroy method) ("Close", "Закрити", "Закрыть"), in the bot-wide
  language (`LocaleProvider.getLocale(null)`). A message sent outside a command knows only its chat,
  not the person, so it cannot pick the person's language;
- callback data: a reserved constant, `sessionbot:close`. It does not start with `/`, so it is never
  a command; nothing else in the starter produces it.

The callback data carries no message id: the handler takes the id from the callback's own message.

## The update handler

In `TelegramUpdateHandler.handleUpdates`, after the addressee filter and in the chat's ordered
`concatMap`, a callback update whose raw callback data equals the reserved constant is handled on
its own:

- it does not fold into the chat's conversation, which stays exactly as it was (an open command
  goes on waiting for its answer; a closed one stays closed);
- it runs no `AuthInterceptor`, guard, handler, router or `/help`;
- the handler closes the message itself, through `EphemeralTimers.close` (below), and emits no
  result. (The handler executes its own results; `CommandsSessionBot` ignores what it emits.)
- a client can send any callback data, so a readable tapped message is closed only when its
  keyboard holds a button with the reserved data; otherwise the tap is ignored (amended after
  review). An inaccessible message has no keyboard to check and is closed by id.

Because it is in the chat's `concatMap`, a close tap waits for a dispatch already running in that
chat, in order. A callback without a message (one from an inline-mode message, which has only an
`inline_message_id`) does nothing; `SinkInboundUpdateBus` already drops those, but the handler does
not rely on it.

### When Telegram refuses the delete

Telegram deletes a message only within 48 hours of sending it. A card that stays until closed, or
one whose timer a restart lost, cannot be deleted after that, and its close button would be dead.
So closing works like this:

1. Cancel a pending delete of the message, if any.
2. Delete it with `MessageSender.delete`. Success, or "already gone" (a double tap, or the timer
   firing first), ends here quietly.
3. If the delete fails with `MessageUnavailableException` (the message can no longer be deleted),
   remove the close button instead, with `editMessageReplyMarkup` through `MessageSender.edit`:
   - the tapped message's inline keyboard (from the callback's message) without every button whose
     callback data is the reserved constant, and without rows left empty; the card and its other
     buttons stay;
   - no keyboard at all when nothing is left; an inaccessible message, whose keyboard is unknown,
     is left as it is (amended after review: nothing proves it had a close button).
4. Any other failure (network, 429, the chat unavailable) is only logged, by `MessageSender`.

## Internals

### Timers and closing

An internal `EphemeralTimers`, built from `MessageSender` and a `Scheduler`, holds the pending
deletes, keyed by chat id and message id:

- `schedule(chatId, messageId, ttl)`: after `ttl` on its `Scheduler`, `MessageSender.delete(chatId,
  messageId)`; a failure is already logged by `MessageSender` and is completed, not re-logged. A
  delete that fires before its handle is stored (a tiny TTL) must not leave a stale entry.
- `cancel(chatId, messageId)`: disposes a pending delete; nothing pending is a no-op.
- `close(chatId, messageId, keyboard)`: the four steps of "When Telegram refuses the delete";
  `keyboard` is the tapped message's `InlineKeyboardMarkup`, `null` when unknown. Completes in every
  case; failures are logged by `MessageSender`.
- On shutdown (the bean is destroyed) every pending delete is disposed; those messages stay.

The `Scheduler` is a constructor argument (`Schedulers.parallel()` in the bean) so tests can use
virtual time.

### Wiring

- `@Bean EphemeralTimers` (internal, not `@ConditionalOnMissingBean`), built from `MessageSender`.
- `@Bean @ConditionalOnMissingBean EphemeralMessages`, default internal `TimedEphemeralMessages`,
  built from `MessageSender`, `EphemeralTimers` and `BotLabels`.
- `TelegramUpdateHandler` gets `EphemeralTimers` through a new constructor that takes it last; its
  existing constructors keep working and build their own, over an `ExecutorMessageSender` of their
  `MessageExecutor` and `Schedulers.parallel()`, so a close tap still works.
- All under the starter's existing token condition (a context without a token is #28).

The close tap does not depend on the `EphemeralMessages` bean: an app that replaces it still has a
working close button wherever a button carries the reserved data.

## What a bot does with it

```java
// a notice that disappears after five seconds
ephemeral.send(SendMessage.builder().chatId(chatId).text("Saved").build(), Duration.ofSeconds(5))

// a detail card the person can close, gone after five minutes anyway
ephemeral.sendClosable(card, Duration.ofMinutes(5))

// a card that stays until closed: add the row to its own keyboard and send it normally
sender.send(SendMessage.builder().chatId(chatId).text(text)
        .replyMarkup(InlineKeyboardMarkup.builder().keyboardRow(ephemeral.closeRow()).build()).build())
```

## Tests

- `TimedEphemeralMessages` over a stub `MessageSender` and a virtual-time scheduler: `send` emits
  the message and deletes it after the TTL, not before; a failed send fails and schedules nothing;
  nothing happens before subscription; `null`/zero/negative TTL throws.
- `sendClosable`: the close row is appended after existing rows; a message without markup gets it
  as its only row; a reply keyboard fails with `IllegalArgumentException` and sends nothing.
- `closeRow()`: caption from `BotLabels` in the bot-wide locale (`uk` gives "Закрити"); callback data
  is the constant.
- `EphemeralTimers`: a cancel prevents the delete; a zero TTL leaves no entry; shutdown disposes all
  pending deletes; `close` deletes and cancels; an already-gone message makes no edit; a refused
  delete (`message can't be deleted`) edits the keyboard to drop only the close button and empty
  rows; a refused delete with an unknown keyboard, or with only the close button, removes the
  keyboard; any other failure makes no edit.
- `TelegramUpdateHandler`:
  - a close tap during an open command yields a `DeleteMessage` for the tapped message, and the
    next answer still completes the command;
  - a close tap outside any command yields only the `DeleteMessage` (no `/help`);
  - a close tap with a denying `AuthInterceptor` is still deleted, with no refusal;
  - a close tap cancels a pending delete of its message;
  - a close tap emits no result;
  - other callbacks are unaffected.
- Auto-configuration: the bean exists with a token; an app's own `EphemeralMessages` wins.

## Documentation

- README, "Sending from your own code": a subsection on messages that delete themselves, the close
  button (including on any keyboard), the in-memory timers, the bot-wide caption, and the 48-hour
  limit (past it, closing removes only the button).
- CHANGELOG, 0.3.0 "Added": `EphemeralMessages`, the `button.close` label, the close tap handled
  before conversations.
- CLAUDE.md, core processing flow: the close tap is handled before the fold.
- Javadoc on the new public type, short.

## Rollout

Merge to `master` through a pull request with green CI. family-iot replaces `Popups` and
`PopupCloseCommand` in family-iot#157 once 0.3.0 is out; its `reply`/`detail`/`ephemeral` become
`send`/`sendClosable` with its own TTLs. Two differences it will meet: `Popups.reply` swallowed a
failed send, while `send` fails the `Mono` (add `.onErrorComplete()` where that matters); and its
caption "❌ Закрити" becomes the `button.close` label, which it can override in
`sessionbot-labels-override`.
