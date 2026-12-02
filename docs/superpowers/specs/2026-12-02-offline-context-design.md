# A context without a token

Date: 2026-12-02
Status: approved (approach A by the owner; the bean set and offline behaviour are the implementer's calls, marked below)
Issue: #28 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive)

## Problem

Without `sessionbot.telegram.token` and `bot-username` the whole auto-configuration backs off, so
`MessageExecutor`, `OutboundMessageBus`, `MessageSender`, `EphemeralMessages`, `CommandMenuService` and
`FileDownloader` disappear. Every application bean that injects one of them then breaks the context.
family-iot mocks `MessageExecutor` and `OutboundMessageBus` in about 44 test classes; only one of them
stubs or verifies the mocks. The tests need the context to start, not to check what was sent.

## Goal

A test, or any context without a token, starts without mocking the starter's beans; nothing reaches
Telegram, and a warning says so. An application that declares these beans itself is untouched.

## Non-goals

- No recording of what would have been sent (a test that checks it still mocks or declares its own bean).
- No command machinery without a token: no `@BotCommand` scan, dispatch, renderers, error handlers,
  `AuthInterceptor` or `CommandsSessionBot`.
- No separate test artifact.

## Approaches

- **A. Offline beans whenever the token is missing** (chosen). Nothing to configure; a production
  context that lost its token starts and stays silent, with a warning at startup.
- **B. Offline beans behind an explicit property.** Production unchanged, but every test module adds a
  line and a newcomer meets "No qualifying bean" first.
- **C. A test-support artifact with a recording executor.** The most explicit; a multi-module build, and
  no help for a local run without a token.

## Design

A second auto-configuration, `SessionBotOfflineAutoConfiguration`, applies exactly when
`SessionBotAutoConfiguration` does not (a `NoneNestedConditions` over the same `@ConditionalOnProperty`).
On creation it logs once at `WARN`: the token or bot username is not set, so the bot is not started and
nothing is sent to Telegram.

Its beans, each `@ConditionalOnMissingBean` like their online twins and with the same bean names
(implementer's call):

| Bean | Offline behaviour |
|---|---|
| `MessageExecutor` | `execute` returns `null`, logged at `DEBUG` |
| `MessageSender` | every call completes empty, without touching the executor |
| `EphemeralMessages` | the usual `TimedEphemeralMessages` over the offline sender: sends complete empty, no timers; `closeRow()` works |
| `OutboundMessageBus` | `send` drops the message (logged at `DEBUG`), `messages()` is empty, so nothing piles up |
| `CommandMenuService` | `refresh` and `reset` complete at once |
| `FileDownloader` | `download` fails with `IllegalStateException`: there are no bytes to return |

The sender completes empty rather than failing because sending to nowhere is not an error for the
application; a download has no meaningful empty result, so it fails (implementer's call).

The offline configuration also declares the labels beans (`sessionbotLabelsMessageSource`,
`LocaleProvider`, `BotLabels`), so `EphemeralMessages` has its caption offline. They stay on
`SessionBotAutoConfiguration` as well, since applications call its bean methods directly (family-iot does
in three tests); the message source setup is shared through a package-private static method.

README: a "Without a token" section. CHANGELOG 0.3.0, Added. CLAUDE.md: the wiring note.

## Tests

- Without a token, or with a token but no bot username: each bean above exists once; no
  `TelegramClient`, `CommandsSessionBot` or `TelegramBotsLongPollingApplication`; the warning is logged.
- With both properties: no offline bean, the online beans as before.
- An application's own `MessageExecutor` wins offline.
- Each offline implementation behaves as in the table.
