# The latest edit of a message wins — design (#181)

## Why

A bot that redraws one message from several places edits it several times at once. In family-iot, each purchase on a
shared list redraws every open copy of the list, and two people buying at once redraw each copy twice. Each call of
`MessageSender` runs on its own on `boundedElastic`, so when Telegram answers slowly an older edit can land after a
newer one, and the message shows the older state until the next redraw. The old `OutboundMessageBus` kept the order
because it was one queue for the whole bot, which serialised every chat.

## Goals

- Per message (`MessageRef`), the calls that change it run one at a time, in the order they were made; calls on
  different messages stay independent and concurrent.
- A call still waiting when a newer one that covers it arrives for the same message is dropped: its `Mono` completes
  empty, with no call to Telegram. The newer call serves the caller's intent.
- A call already in flight is never cancelled by a newer one, since it may have landed; the next one waits for it.
- A delete that comes after an edit wins too: it runs after the edits made before it.
- Nothing is kept for a message once it has no call waiting or in flight.

## Non-goals

- Methods a command or handler returns as they are (a raw `EditMessageText` from an `@OnCommand` method) are executed
  by `TelegramUpdateHandler.executeResult` through `MessageExecutor.execute`, not through `MessageSender`. They stay as
  they are: within one chat they already run in order. A `Screen` or `Response` result goes through `MessageSender`,
  so it is ordered.
- An app's own `MessageSender` bean replaces `ExecutorMessageSender`, and with it this ordering.
- The batch delete, `delete(chatId, Collection<Integer>)`, is not ordered: it removes a conversation's prompts, which
  nothing redraws, and taking the turn of up to 100 messages at once is not worth it.
- No setting to turn it off: an app gets the same final state with fewer calls.
- `LiveMessages.refresh` (#169, 0.12.0) is built on `ScreenSender`, so it gets this without work of its own.

## Anti-goals

- A newer call must never drop a waiting one whose change it does not carry: a keyboard-only edit must not drop a
  waiting text edit, or the text change is lost.
- Two bots in one JVM must never share a queue: their message ids overlap (a private chat's id is the user's id for
  every bot), and one bot's edit would drop the other's.
- A call whose caller acts on Telegram's answer must never be dropped: the keyboard drop that proves a replaced card is
  the bot's own (`MessageScreenSender.removed`) would pass unchecked, and the delete after it could remove a member's
  message.

## Approaches

- (A) At the screen level: each `ScreenSender` or `Response` operation on a card (an edit, a `show` with its fallback
  of sending a new message and deleting the old one) holds the message's turn. It leaves `MessageSender.edit` and
  `delete` called directly, and the deletes of `SelfDeletingMessages` and the close button, unordered.
- **(B) At the level of one Telegram call, in `ExecutorMessageSender`. Chosen by the owner.** Each edit or delete takes
  the turn of the message it names. Everything the starter sends through `MessageSender` is ordered: an app's redraws,
  `ScreenSender`, the steps of a `Response`, the timed and close-button deletes. A `show` whose message is gone is no
  longer one unit: its edit, its send and its delete each take their turn, so two `show`s of one gone message can each
  send a new one, as they can today.
- (C) Both levels: an operation holding a message's turn would wait for its own inner calls. Rejected.

A dropped call when the call that covered it fails:

- **(1) It completes at once; only the newer call's caller hears of a failure, and deletes and `execute` drop nothing.
  Chosen by the owner.** The next redraw repairs a failed one.
- (2) It waits for the newer call and fails with its failure. More honest, but each dropped `show` of a gone card
  would then send a message of its own in the card's place, and the failure would be logged once per caller.

## Decided

- **Which calls take a turn.** In `ExecutorMessageSender`:
  - `edit(method)`;
  - `delete(chatId, messageId)` and `delete(MessageRef)`;
  - `execute(method)` when the method is an edit or a single delete.

  Sends (`send`, `sendWithResult`, `sendMediaGroup`) make a new message and take no turn.
- **The message a call names** is a `MessageRef`, read from the method:
  - `EditMessageText`, `EditMessageCaption`, `EditMessageMedia`, `EditMessageReplyMarkup`, `EditMessageLiveLocation`,
    `StopMessageLiveLocation`: `MessageRef.Chat` from the chat id, message id and business connection id, or
    `MessageRef.Inline` from the inline message id;
  - `EditEphemeralMessageText`, `EditEphemeralMessageCaption`, `EditEphemeralMessageMedia`,
    `EditEphemeralMessageReplyMarkup`: `MessageRef.Ephemeral`;
  - `DeleteMessage` and `DeleteEphemeralMessage`: the message it deletes;
  - `delete(MessageRef)`: the ref given, so a business message, whose `DeleteBusinessMessages` carries no chat id,
    takes its turn too.

  A method that names no single message (a `DeleteMessages`, a `DeleteBusinessMessages` passed to `execute`) takes no
  turn. `StopPoll`, `EditMessageChecklist` and `EditMessageWidgetData` stay out: nothing in the starter redraws them,
  and widget data is a partial update, which the rule below would get wrong.
- **What covers what.** Only an `edit` drops anything, and only a waiting `edit` of the same message whose change it
  carries:
  - an edit covers a waiting edit of the same method (an `EditMessageText` covers an `EditMessageText`), since each
    sets the whole of what that method changes, the keyboard included;
  - a text, caption, media or live-location edit also covers a waiting keyboard-only edit, since it sets the keyboard
    too;
  - a keyboard-only edit covers only a waiting keyboard-only edit.

  A delete covers nothing and is covered by nothing: it waits its turn, so it still lands after the edits made before
  it, and a delete Telegram refuses (a message over 48 hours old, a dice) loses no edit. `execute` takes its turn but
  covers nothing and is never dropped, since its caller reads the answer; the keyboard drop in
  `MessageScreenSender.removed` goes through it, treating "not modified" as done as `edit` does. A call that covers
  nothing waits behind the others, in order.
- **Order** is the order the calls' `Mono`s are subscribed, as they are cold: a `Mono` made and subscribed later is
  the newer call.
- **A dropped call** completes empty at once, as if done, logged at DEBUG. `ScreenSender.edit` therefore completes,
  and `ScreenSender.show` emits the card's ref, as after an edit that landed. When the newer call then fails, only its
  own caller hears of it; the message keeps whatever landed last, until the next redraw.
- **Release.** A message's turn passes to the next waiting call when the call in flight ends in any way: success,
  failure, or its caller cancelling it (which interrupts the call, as today). A failure is the failing call's own; the
  next call runs regardless.
- **Timeouts.** `withTimeout` bounds the caller's whole wait, its turn included, as `TimedMessageSender` does today. A
  waiting call whose caller times out or cancels leaves the queue without a call. A hanging call holds its message only
  until its own caller's timeout, or the HTTP client's, ends it.
- **Who shares the queues.** Every `ExecutorMessageSender` over one `MessageExecutor` shares one set of queues: the
  `MessageSender` bean, its `quiet()` and `withTimeout` views, and the one `TelegramUpdateHandler` builds for
  `DeletionTimers`. Two executors, as two bots have, never share.
- **No leak.** A message's queue is removed when its last call ends.
- **Logging.** The queue logs nothing above DEBUG; a call's failure is logged by the sender, once, as today.
- **Docs.** `MessageSender`'s class javadoc gets one sentence on the order; the README's section on sending from app
  code says it; CHANGELOG 0.11.0 notes it under Changed (a superseded edit no longer reaches Telegram); CLAUDE.md's
  "Sending from app code" names the class that does it.

## Left to the builder

- The queue's class and its name, and how the senders over one executor find the same queues (for example a map from
  the executor, held weakly, so a test's executor does not stay).
- How a call is matched to its message: one helper from a method to an `Optional<MessageRef>`, beside
  `TelegramCallClassifier.chatIdOf`.
- The tests: a `MessageExecutor` whose calls block until a test lets them go is enough to show the order, a dropped
  call, a released turn after a failure and a cancel, and two messages running at once.
