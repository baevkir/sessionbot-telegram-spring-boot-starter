# A placeholder while a command works, and a home card — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** `Response.progress`/`progressOnCard` and the opt-in home card of #173.

**Architecture:** a `Progress` and a `Home` step of `Response`, carried out by `ResponseExecutor`; `HomeCard` builds
the card from `CommandsFactory`, guards and `RegisteredCommand.button()`; `TelegramUpdateHandler` answers an
undeclared `/start` with it.

**Tech Stack:** Java 25, Spring Boot 4.1, Reactor, telegrambots 10.

**Spec:** `docs/superpowers/specs/2026-12-31-progress-and-home-card-design.md`

## Global Constraints

- No compiler warning; an existing bot changes nothing without `progress`, `home()` or a `button`.
- `ResponseExecutor`'s 4-argument constructor stays (tests use it): progress delay 1 s, no home card.

## Review Focus

- A result slower than the delay must still arrive after the race (the losing subscriber must not cancel it).
- A failing result must reach the command's error handling, not be logged as a failed step.
- Typing must stop once the result comes, also when it fails.
- A guarded command must not reach a denied viewer's home card.
- An app's own `/start` must not be followed or replaced by the card.

---

### Task 1: `Response.progress` and `progressOnCard`

**Files:** `screen/Response.java`, `internal/ResponseExecutor.java`, `autoconfigure/SessionBotProperties.java`,
`autoconfigure/SessionBotAutoConfiguration.java`; test `internal/ResponseProgressTest.java`; README, CHANGELOG,
CLAUDE.md.

**Interfaces:** `Response.progress(Screen, Mono<Response>)`, `Response.progressOnCard(Screen, Mono<Response>)`,
`record Response.Progress(Screen placeholder, Mono<Response> result, boolean onCard)`;
`ResponseExecutor(ScreenRenderer, MessageScreenSender, MessageSender, BotLabels, Duration progressDelay)` (Task 2
adds a `HomeCard` parameter).

- [ ] Tests (RED): aSlowResultReplacesThePlaceholder (send, then the first screen edits it, the other steps run),
  aFastResultSkipsThePlaceholder, aFailingResultDeletesThePlaceholderAndFails, aResultWithoutAScreenDeletesThePlaceholder,
  progressOnCardShowsThePlaceholderOnTheCard, typingRepeatsUntilTheResult, aPrivateConversationShowsNoTyping,
  aPromptDropsProgress.
- [ ] Implement; property `progress-delay` (default 1s).
- [ ] Suite green; docs; commit.

### Task 2: the home card

**Files:** `annotation/OnCommand.java`, `internal/RegisteredCommand.java`, `internal/MethodCommand.java`,
`internal/OnCommandChecks.java`, `internal/HomeCard.java` (new), `screen/Response.java`, `internal/ResponseExecutor.java`,
`internal/TelegramUpdateHandler.java`, `i18n/BotLabels.java`, the three label bundles; tests `internal/HomeCardTest.java`,
`OnCommandChecksTest`, `autoconfigure/OnCommandHandlersTest`; README, CHANGELOG, CLAUDE.md.

**Interfaces:** `OnCommand.button()`, `RegisteredCommand.button()` (default `""`), `HomeCard.screen(CommandContext)
→ Mono<Optional<Screen>>`, `Response.home()`, `record Response.Home()`, `BotLabels.homeTitle(CommandContext)`.

- [ ] Tests (RED): the card lists the buttons in menu order, leaving out hidden, buttonless and denied commands;
  `Response.home()` sends it and sends nothing without buttons; an undeclared `/start` gets the card, a declared one
  only its own answer, and with no button `/help`; two buttons, and a hidden command's button, fail startup; a tap on
  a card button starts its command.
- [ ] Implement.
- [ ] Suite green; docs; commit.
