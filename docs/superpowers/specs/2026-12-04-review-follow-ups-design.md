# Follow-ups from the 0.3.0 reviews

Date: 2026-12-04
Status: approved (the owner took #46 as written; the decisions below are the implementer's calls)
Issue: #46 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT

The minor findings the final reviews of #24–#28, #44, #53, #41/#45 and #42 deferred, in one pass.

## Code

- **A command's own answer to a tap is claimed before it is sent.** `CallbackAnswers.Pending` travels in
  the Reactor context of the tap's dispatch; `dispatchCommand` asks `Pending.claim(answer)` before it
  executes an `AnswerCallbackQuery`. A claim for this tap marks it answered, so the deadline cannot answer
  it too; when the deadline answered first, the command's late answer is not sent (Telegram would refuse
  it). This replaces `Pending.sent(results)`.
- **A refused automatic answer is logged at DEBUG.** `CallbackAnswers` answers through `executeOrThrow`
  and catches the `TelegramApiException` ("query is too old" after a long dispatch) instead of letting
  the default executor log it as an error.
- **`EphemeralTimers`** logs a failed delete or edit at DEBUG (the default `MessageSender` already logs
  each failure once, so WARN would log it twice), and after `shutdown()` schedules nothing; a `schedule`
  racing the shutdown disposes its own timer.
- **The old `TelegramUpdateHandler` constructors** build their close-tap sender without the
  `executeOrThrow` warning: an app that builds the handler itself may never use `MessageSender`.
- `ConversationState.getCallbackMessage()` falls back to `getOpeningCallbackMessage()`.
- `OfflineFileDownloader`'s message names both properties.

## Docs

- README: offline, `executeOrThrow` throws; `language` already acts offline (the "inert" sentence); the
  `spring.autoconfigure.exclude` opt-out when an app's bean names clash with the offline ones; the
  reserved callback data `sessionbot:close`; `sendClosable` adds its row to the `SendMessage` it is
  given; a `MessageSender` of your own should log its failures; a literal segment after a placeholder
  (`{size}&go`) cannot be asked again once its answer is rejected, so put literals first; a double blank
  line.
- `getOpeningCallbackMessage()` javadoc: empty when no button opened the context.
- CHANGELOG: the refresh entry's wording. CLAUDE.md: the `refreshContext` note keeps the prompts for the
  cleanup.
- The #28 plan notes that the labels beans stayed on `SessionBotAutoConfiguration`.

## Tests

- `CallbackAnswers`: a claim of this tap stops the automatic answer; after the deadline a claim is refused;
  another tap's answer is not claimed; a refused automatic answer does not throw.
- Through the handler: a command's answer after the deadline is not sent.
- `EphemeralTimers`: nothing is scheduled after `shutdown()`.
- The old handler constructor logs no `executeOrThrow` warning.
- Offline: a username without a token; a whitespace-only token (not trimmed); the app's `MessageSender`
  under the offline `EphemeralMessages`; no offline warning online.
- `OfflineCommandMenuService` overrides every public method `CommandMenuService` declares.
- `TelegramHtml.escape("&amp;")` is `&amp;amp;`; `getOpeningCallbackMessage()` is the card after a typed
  answer.
- Choices: a rejection in the middle followed by the later answers; a provider that returns nothing
  rejects every answer of an `onlyOptions` parameter.
- Refresh: the exact deleted ids, with two refreshes in a row; `refreshRebuildSemantics` calls `refresh`.
- Style: import order in the date and time renderers, a double blank line in their tests, a local
  `runner` that shadows a field.

## Not done

- A `refreshContext` button that carries answers after the opening update was rejected re-brings the
  rejected answer; rare, and it needs positional answers to fix (as the literal case does).
