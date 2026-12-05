# Use only current telegrambots API (#83)

Date: 2026-12-05 · Status: approved by the owner · Milestone 0.5.0

## Intent

The starter uses only the current API of telegrambots, its parent library; deprecated API breaks every bot built
on the starter when the next telegrambots major removes it (owner's rule). telegrambots 10.4 deprecated two things
the starter uses.

## Design

- **Intake.** `CommandsSessionBot` extends `DefaultLongPollingUpdateConsumer` instead of implementing the deprecated
  `LongPollingSingleThreadUpdateConsumer`. Each bot gets its own single-thread executor instead of one static
  executor for the whole JVM. The executor also keeps the poll loop isolated: `BotSession` polls with
  `scheduleAtFixedRate`, so an exception escaping `consume` on the poll thread would stop polling for good. Updates
  still reach the inbound bus one at a time and in order, as its unicast `FAIL_FAST` sink requires.
  `consume(Update)` logs and drops an update the bus refuses, instead of letting the executor's default handler
  print it. `close()` (called when the bot's session closes) shuts the executor down; later updates are discarded.
- **Sending.** `TelegramClientMessageExecutor` sends every `CallbackReplyMethod` that is not a `BotApiMethod` with
  `TelegramClient.executeWithResult` instead of the deprecated typed `execute(SendPhoto | SendDocument | …)`
  overloads. One case replaces nine, and `SendRichMessage`, which the switch did not know, becomes sendable. A
  callback-only result (an ephemeral reply with no message, #80) is not supported yet: it fails with a
  `TelegramApiException` saying so, as the deprecated overloads rejected it before.
- **Guard.** The compiler shows deprecations and fails on any warning (`showDeprecation`, `failOnWarning`), in main
  and test code. Today javac's only warnings are these deprecations. A dependency update that deprecates something
  the starter uses then turns its CI run red.

## Not changed

The starter's public API. The non-deprecated multipart cases (`SendMediaGroup`, `SendPaidMedia`,
`EditMessageMedia`, …) stay as they are.

## Approaches

- Intake: `DefaultLongPollingUpdateConsumer` (chosen, telegrambots' own replacement), or implementing
  `LongPollingUpdateConsumer` and emitting on the poll thread. That saves a thread, but a failure would stop
  polling, so every emit would need its own guard.
- Sending: one `CallbackReplyMethod` case (chosen), or a one-for-one swap of the nine cases (no new reach).
