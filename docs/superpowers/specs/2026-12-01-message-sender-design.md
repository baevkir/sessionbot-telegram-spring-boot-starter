  # MessageSender: send, edit and delete, and know what happened

Date: 2026-12-01
Status: approved
Issue: #24 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive, no breaking change)

## Problem

A bot's own code (a scheduler, a notifier, a command that manages a card) often needs the outcome
of a Telegram call: the new message, to edit or delete it later, or whether an edit went through,
so it can send a fresh message instead. The starter offers two ways to send, and neither tells:

- `MessageExecutor.execute` blocks, and by contract never throws: it logs a failure and returns
  `null`. The reason (a refusal, a missing message, a blocked bot, a timeout) is gone by the time
  the caller sees it.
- `OutboundMessageBus.send` is fire-and-forget.

So every consuming app wraps `MessageExecutor` itself. family-iot keeps three diverging copies of
such a wrapper (`MessageSender` in three bots): the same action is `editNow` in one and `tryEdit`
in another, and `delete` waits for Telegram's answer in one and does not in another. They reduce
every failure to "empty" or `false`, which has already caused a bug: Telegram answers an edit that
changes nothing with "message is not modified", the wrapper read that as a failure, and the bot
sent the digest a second time. They also put a Reactor `timeout` around the blocking call, which
does not cancel the HTTP request: a message that arrives after the timeout is then sent again.

## Goal

One public bean that sends, edits and deletes reactively and reports the outcome as Reactor
signals: the `Mono` completes on success and fails with a typed exception that says why. A caller
handles the case it cares about with the ordinary operators (`onErrorResume` by type,
`retryWhen`, `onErrorComplete`), and the starter knows the Telegram answers that are really
successes.

## Non-goals

- No retries and no rate limiting. A 429 carries `retryAfter`; retrying is the caller's choice.
- No fire-and-forget methods: `OutboundMessageBus` stays the way to send without waiting.
- No change to `MessageExecutor.execute` or to `OutboundMessageBus`. Command results change in one
  way only (see "Inside a command method").
- No Reactor timeout of its own (see "Timeouts").

## Approaches

How a failure reaches the caller:

- **A. Never fail, as family-iot does:** `Mono<Integer>` / `Mono<Boolean>`, any failure is empty
  or `false`. Easiest to port, but keeps the "not modified" trap and the duplicates for everyone.
- **B. A result value with a reason:** edit and delete return a sealed outcome (done / message
  unavailable / failed) that every caller unpacks; `send` stays "message or empty". Never breaks a
  chain, but it is a type of our own to learn, and `send` either loses the reason or gets verbose.
- **C. Reactor errors with typed exceptions (chosen).** Success completes the `Mono`; a failure is
  `Mono.error` with an exception whose type says what happened. Idiomatic Reactor (as `WebClient`
  does), every method including `send` reports its reason, and "chat unavailable" comes at no
  extra cost. The price: an uncaught failure travels down the chain. In a loop over several chats
  one failure ends the loop unless the caller adds `onErrorComplete()`/`onErrorResume`, and in a
  command method it reaches the error handlers (by default the generic error reply).

What a command method may return, given that `send` emits a `Message`:

- **Only methods, as today:** a README rule "in a command, return `send(...).then()`". No change to
  command handling, but `return sender.send(card)` is natural to write and fails only at run time,
  after the message went out.
- **Values that are not Telegram methods are skipped (chosen).** `return sender.send(card)` just
  works, so `MessageSender` is the way to send in commands too. The price: a command that returns
  some unrelated value by mistake goes quiet instead of answering with the generic error.

## API

### `MessageSender` (package `io.github.baevkir.sessionbot`)

An interface, like `MessageExecutor` and `FileDownloader`, so an app can mock or replace it.

```java
public interface MessageSender {

    /** Sends a message of any kind that answers with a Message: text, photo, document, video, ... */
    Mono<Message> send(PartialBotApiMethod<Message> method);

    /** Sends an album; one Message per item, in order. */
    Mono<List<Message>> sendMediaGroup(SendMediaGroup group);

    /** Edits a message: text, caption, reply markup, media, ... "Not modified" completes normally. */
    Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit);

    /** Deletes one message. One that is already gone completes normally. */
    Mono<Void> delete(String chatId, Integer messageId);

    /** Deletes several messages of one chat with deleteMessages, 100 per call. Empty: no call. */
    Mono<Void> delete(String chatId, Collection<Integer> messageIds);

    /** Any other method, with the same failure types and no success remapping. */
    <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method);
}
```

Every `Mono` is cold: nothing is sent until it is subscribed. Each call blocks a
`Schedulers.boundedElastic()` thread, not the subscriber's.

`delete(chatId, messageId)` with a `null` id completes without a call (a card that was never
sent). `edit` accepts any method on purpose: the edit methods have no common type below
`PartialBotApiMethod`, and `EditMessageMedia` is not a `BotApiMethod`.

### Failures (package `io.github.baevkir.sessionbot`, next to `FileTooLargeException`)

```
TelegramCallException (RuntimeException)         anything else: 429, 5xx, network, timeout,
├── MessageUnavailableException                    unsupported method, no result
└── ChatUnavailableException
```

`TelegramCallException` exposes:

- `method`: the `PartialBotApiMethod<?>` that failed;
- `chatId`: `String`, read from the method's public `getChatId()` when it has one (most send and
  edit methods do), else `null`; for `delete` it is the given chat id;
- the Telegram error code: `Integer`, `null` when Telegram did not answer;
- Telegram's description: `String`, `null` likewise;
- `retryAfter`: `Duration`, from the response parameters of a 429, else `null`.

Its cause is the original exception. Each of the three types has one public constructor taking
all of these (any may be `null`) and the cause, so an app can build one in a test, e.g. to make a
mocked `MessageSender` fail. The two subtypes add nothing; their type is the information. (The
method and chat id are there so an `ErrorHandler` for one of these types, which receives only the
exception and not the `CommandContext`, can still answer in the right chat.)

### Classification

Telegram has no structured error codes beyond the HTTP-like `error_code`, so the description is
matched case-insensitively as a substring. One classifier serves every method; `edit` and
`delete` additionally turn two answers into success.

| Telegram answers | `edit` | `delete` | `send`, `execute` |
|---|---|---|---|
| `message is not modified` | completes | — | `TelegramCallException` |
| `message to delete not found` | — | completes | `TelegramCallException` |
| `message to edit not found`, `message can't be edited`, `message can't be deleted`, `MESSAGE_ID_INVALID` | `MessageUnavailableException` | `MessageUnavailableException` | `MessageUnavailableException` |
| error code 403 (blocked, kicked, deactivated, can't initiate), `chat not found` | `ChatUnavailableException` | `ChatUnavailableException` | `ChatUnavailableException` |
| anything else, or no answer at all | `TelegramCallException` | `TelegramCallException` | `TelegramCallException` |

The table is the starting set; a description not in it falls to the last row, which is the safe
default ("don't assume the message is gone").

### Logging

`MessageSender` logs each failure once at `WARN`: the method name (`editMessageText`), the chat id
when the method has one, the class of the failure and Telegram's description. A stack trace is
logged only when Telegram did not answer (network, timeout). A success remapped from an error
answer is logged at `DEBUG`. A caller does not need to log again.

## Internals

### Getting the reason out of `MessageExecutor`

`MessageExecutor` gains a default method; existing implementations keep compiling and working:

```java
default <T extends Serializable> T executeOrThrow(PartialBotApiMethod<T> method)
        throws TelegramApiException {
    T result = execute(method);
    if (result == null) {
        throw new TelegramApiException("No result for " + method.getMethod());
    }
    return result;
}
```

A custom `MessageExecutor` (or a mock in a test) therefore works with `MessageSender` unchanged;
its failures arrive as a `TelegramCallException` without a code or description.

`TelegramClientMessageExecutor` overrides it: the current type switch moves into
`executeOrThrow`, which lets `TelegramApiException` through without logging, and `execute` becomes
"call `executeOrThrow`, log and return `null` on a failure", so its behaviour and log output stay
as they are. A method type the switch does not support makes `executeOrThrow` throw (wrapped by
`MessageSender` into a `TelegramCallException`); only `execute` keeps routing it through the error
handlers as today.

### The default implementation

An internal class (e.g. `ExecutorMessageSender`) over `MessageExecutor.executeOrThrow`:
`Mono.fromCallable(...)` on `boundedElastic`, then the classifier maps any thrown exception to the
right `TelegramCallException` type, and `edit`/`delete` apply their success remapping.
`delete(chatId, ids)` drops `null` ids, splits the rest into chunks of 100 and sends them in order
with `DeleteMessages`; the first failing chunk fails the `Mono`, and the chunks after it are not
sent.

Bean: `@Bean @ConditionalOnMissingBean MessageSender` in `SessionBotAutoConfiguration`, built from
the `MessageExecutor` bean, under the same token condition as the rest of the starter. (A context
without a token is #28.)

### Timeouts

There is no Reactor timeout. The HTTP client of the message executor already gives up on its own
(OkHttp's defaults, 10 seconds to connect, read and write), and that failure arrives as a
`TelegramCallException` once the request has really ended. A Reactor timeout around the blocking
call would fire while the request may still land, which is how duplicates appear. A caller that
needs a shorter bound adds `.timeout(...)` itself, knowing the call may still succeed.

### Inside a command method

A `@CommandMethod` may return any `MessageSender` `Mono`, `send` and `execute` included.

Today `InvocationResultResolver` casts every element a command returns to `PartialBotApiMethod`, so
the `Message` that `send` emits throws `ClassCastException` after the message went out: the caller
gets the generic error reply, the conversation's prompts are not cleaned up, and the chat's stream
ends. From now on the resolver skips any element that is not a `PartialBotApiMethod` (logged at
`DEBUG`) and passes the rest on as before; a skipped element ends nothing, so the command completes
and cleans up normally. Skipping is per element and not recursive: a `List<Message>` from
`sendMediaGroup` is one skipped element. Only this path, which throws today, changes.

A failure is wrapped in `BotCommandException` like any other; `ErrorHandlerFactory` walks the
cause chain from the innermost exception, so an app can register an
`ErrorHandler<ChatUnavailableException>` (or any of the three) and it wins over the generic
`BotCommandErrorHandler` reply.

## What a bot does with it

```java
// the id of a card to edit later; a failure must not fail the write that triggered it
sender.send(card).map(Message::getMessageId).onErrorComplete()

// edit the card, or send a fresh one when it is gone
sender.edit(update)
      .onErrorResume(MessageUnavailableException.class, ex -> sender.send(fresh).then())

// tidy up; whatever is already gone is fine
sender.delete(chatId, promptIds).onErrorComplete()

// back off on 429
sender.send(message).retryWhen(Retry.from(signals -> ...retryAfter...))
```

## Tests

- Classifier: each row of the table, for each method family, from a `TelegramApiRequestException`
  built with an `ApiResponse` (error code, description, `retry_after`), plus a plain
  `TelegramApiException` (no answer) and an unknown description.
- `ExecutorMessageSender` over a stub `MessageExecutor`: `send` yields the message; `edit` and
  `delete` complete on their remapped answers; `delete` with `null`, an empty list, 3 ids and 250
  ids (three calls of 100/100/50, in order; a failing second chunk stops the third); nothing is
  called before subscription.
- `MessageExecutor` default `executeOrThrow`: a `null` from `execute` throws; a result passes.
- `TelegramClientMessageExecutor`: `executeOrThrow` rethrows the client's exception unlogged;
  `execute` keeps returning `null` and logging.
- Auto-configuration: the bean exists with a token, backs off for an app's own `MessageSender`.
- Command results: `InvocationResultResolver` skips a `Message`, a `Boolean` and a `List` and keeps
  the methods around them, in order; a command returning `sender.send(...)` sends once, completes
  its conversation (prompts deleted) and sends no error reply, in the dispatcher and update-handler
  suites.

## Documentation

- README: a section "Sending from your own code" with the examples above, the failure types and
  the note that each `Mono` is cold.
- CHANGELOG, 0.3.0 "Added": `MessageSender`, the three exceptions, `MessageExecutor.executeOrThrow`.
  "Changed": a value a command returns that is not a Telegram method is skipped instead of failing
  the command.
- Javadoc on the new types, short.

## Rollout

Merge to `master` through a pull request with green CI. Before 0.3.0 is released, check on a real
bot: "message is not modified", "message to delete not found", a 48-hour-old message, and what
`deleteMessages` answers when one of its ids cannot be deleted (the Bot API documents only that
missing ids are skipped). family-iot moves to it in family-iot#157 once 0.3.0 is out.
