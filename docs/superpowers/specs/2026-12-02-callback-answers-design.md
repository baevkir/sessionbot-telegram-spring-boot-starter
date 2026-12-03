# Answer every callback query

Date: 2026-12-02
Status: approved (the owner took #53 as written; the timing below is the implementer's call)
Issue: #53 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive)

## Problem

Telegram clients show a progress indicator on a pressed callback button until the bot calls
`answerCallbackQuery`. Neither the starter nor family-iot calls it, so every tap keeps spinning until
Telegram gives up.

## Goal

The starter answers every callback query it handles, once, without text, so the indicator stops; a
command that answers the tap itself (a toast or an alert) is not answered again.

## Non-goals

- No toast API: the reply builder (#54) brings one. Until then a command returns its own
  `AnswerCallbackQuery`.
- Taps the bot never handles (an inline-mode callback with no message, an update dropped before it
  reaches its chat's stream) are not covered.

## Approaches

- **A. Answer as soon as the tap arrives.** Never late, simplest; but a command can no longer answer
  with a toast, since the query is already answered.
- **B. Answer when the tap's dispatch ends.** Lets a command answer itself; a slow command keeps the
  indicator spinning and may answer after Telegram's own timeout.
- **C. B, with a deadline counted from the tap's arrival** (chosen): answered when the dispatch ends or
  at the deadline, whichever comes first. A command that answers before the deadline shows its toast;
  after it, its own answer is too late and Telegram refuses it.

## Design

- Internal `CallbackAnswers(MessageExecutor, Duration timeout, Scheduler)`:
  - `arrived(UpdateWrapper)` returns a `Pending` for the update; for a callback query it starts the
    deadline, for anything else it owes nothing.
  - `Pending.sent(results)` notes the methods the dispatch executed; an `AnswerCallbackQuery` for this
    query id means the command answered it.
  - `Pending.settle()` stops the deadline and answers (`AnswerCallbackQuery` with the query id only)
    unless the query was already answered by the deadline or the command. It answers at most once.
- `TelegramUpdateHandler.handleUpdates` maps each update to its `Pending` as it arrives in the chat's
  stream, before the queue of `concatMap`, so the deadline counts while the tap waits its turn (amended
  after review: `concatMap` takes a prefetch for this, since without one it pulls the next update only
  after the previous dispatch; behind a dispatch that blocks the chat's thread a tap still reaches the
  queue only once it ends); after the
  update's dispatch it calls `sent` with the results and `settle` on any end — completion, error or
  cancellation. Close taps, guard denials, bare taps and failures are therefore all answered. A tap
  queued behind an update that ends the chat's stream is still answered by its deadline.
- `TelegramUpdateHandler` gets a constructor that takes the `CallbackAnswers` last; the existing ones
  default to `new CallbackAnswers(messageExecutor, Duration.ofSeconds(3), Schedulers.boundedElastic())`.
- New property `sessionbot.telegram.callback-answer-timeout` (`Duration`, default `3s`), used by the
  auto-configuration.

## Docs

README: a sentence where buttons are described and a row in the configuration table. CHANGELOG 0.3.0:
Added. CLAUDE.md: the core flow.

## Tests

- `CallbackAnswers`: a tap is answered once when settled; a slow tap at the deadline, and not again when
  settled; a tap the command answered is not answered, now or at the deadline; another query's answer
  does not count; a message owes nothing.
- Through the update handler: a tap is answered after its dispatch; a typed command is not; a close tap
  is; a tap whose dispatch fails is; a command that answers the tap itself is answered once, with its
  text.
- The property binds.
