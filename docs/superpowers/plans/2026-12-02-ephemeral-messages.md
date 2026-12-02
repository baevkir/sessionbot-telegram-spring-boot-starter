# Ephemeral Messages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An `EphemeralMessages` bean that sends messages which delete themselves after a TTL, and a close button whose tap the update handler handles before conversations.

**Architecture:** An internal `EphemeralTimers` holds pending deletes and performs a close (cancel, delete, or drop the close button when Telegram refuses), all through `MessageSender`. `TimedEphemeralMessages` sends through `MessageSender` and schedules on the timers. `TelegramUpdateHandler` recognises the reserved callback data before folding and closes through the same timers.

**Tech Stack:** Java 25, Spring Boot 4.1 auto-configuration, Project Reactor (`VirtualTimeScheduler`, `PublisherProbe` in tests), telegrambots 10.0.0, JUnit 5 + AssertJ + Mockito.

**Spec:** `docs/superpowers/specs/2026-12-01-ephemeral-messages-design.md` (issue #25)

## Global Constraints

- Additive only: existing `TelegramUpdateHandler` constructors keep working; no change to how other updates are folded or dispatched.
- Public type: `io.github.baevkir.sessionbot.EphemeralMessages`; implementations (`EphemeralTimers`, `TimedEphemeralMessages`) in `io.github.baevkir.sessionbot.internal`.
- Reserved callback data: exactly `sessionbot:close`, compared against the raw callback data.
- Close caption: label `button.close` — `Close` (default bundle), `Закрити` (uk), `Закрыть` (ru) — resolved in the bot-wide locale (`LocaleProvider.getLocale(null)`).
- The close tap runs no `AuthInterceptor`, guard, handler, router or `/help`, emits no result, and is not answered with `answerCallbackQuery`.
- All Telegram calls go through `MessageSender`; timers run on a `Scheduler` passed in (`Schedulers.parallel()` in beans).
- Owner's Java style: members public-first, then private helpers, nested types last; no one-letter identifiers except `i`/`j` in a classic `for`; Lombok `@Slf4j`, never `ex.getMessage()` alongside `ex`; short javadoc; `getFirst()`/`getLast()`.
- Commits: `feat:`/`test:`/`docs:` prefixes, no AI attribution trailers, never stage `target/`, `.idea/`, `.DS_Store`.
- An IDE compiles into `target/classes` without Lombok: always run Maven with `clean` (`mvn -B -q clean test -Dtest=...`); the whole build is `mvn -B clean verify` (400 tests pass on `master`).

## Review Focus

1. A keyboard built with `InlineKeyboardMarkup.builder()` holds immutable lists: `sendClosable` must build a new keyboard rather than add to the existing one — test in Task 2.
2. `sendClosable` called again on the same `SendMessage` (a retry after a failed send) must not add a second close row — test in Task 2.
3. A keyboard with URL or web-app buttons (no callback data) beside the close button: dropping the close button keeps them and does not throw — test in Task 1.
4. A close tap whose callback message is an `InaccessibleMessage`: the message is still deleted by id, with the keyboard treated as unknown — test in Task 3.
5. A delete that fires, or is cancelled, leaves no pending entry, so a long-running bot does not accumulate them — test in Task 1.

---

### Task 1: `EphemeralTimers` — pending deletes and closing

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/EphemeralTimers.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/EphemeralTimersTest.java`

**Interfaces:**
- Consumes: `MessageSender.delete(String, Integer)`, `MessageSender.edit(PartialBotApiMethod<?>)`, `MessageUnavailableException`, `TelegramCallException` (from #24, on `master`).
- Produces (`public class EphemeralTimers`, `@Slf4j`):
  - `public static final String CLOSE_DATA = "sessionbot:close";`
  - `public EphemeralTimers(MessageSender messageSender, Scheduler scheduler)`
  - `public void schedule(String chatId, Integer messageId, Duration ttl)`
  - `public void cancel(String chatId, Integer messageId)`
  - `public Mono<Void> close(String chatId, Integer messageId, InlineKeyboardMarkup keyboard)` — `keyboard` may be `null` (unknown)
  - `@PreDestroy public void shutdown()`
  - `int pendingCount()` (package-private, for tests)

- [ ] **Step 1: Write the failing tests**

Setup: `sender = Mockito.mock(MessageSender.class)` with `delete(anyString(), anyInt())` and `edit(any())` returning `Mono.empty()` by default; `scheduler = VirtualTimeScheduler.create()`; `timers = new EphemeralTimers(sender, scheduler)`. A close button is `InlineKeyboardButton.builder().text("Close").callbackData(EphemeralTimers.CLOSE_DATA).build()`.

- `deletesAfterTheTtlNotBefore` — `schedule("42", 7, ofSeconds(5))`; after `advanceTimeBy(ofSeconds(4))` no `delete`; after one more second `delete("42", 7)` once and `pendingCount()` is 0.
- `cancelPreventsTheDelete` — schedule, `cancel("42", 7)`, advance a minute: no `delete`, `pendingCount()` 0.
- `aZeroTtlLeavesNoEntry` — `schedule("42", 7, Duration.ZERO)` then `advanceTime()`: `delete` once, `pendingCount()` 0.
- `aFailedDeleteIsCompletedQuietly` — `delete` returns `Mono.error(new TelegramCallException(null, "42", 400, "x", null, null))`; schedule and advance: no exception escapes, `pendingCount()` 0.
- `shutdownDisposesEveryPendingDelete` — schedule two messages, `shutdown()`, advance an hour: no `delete`, `pendingCount()` 0.
- `closeDeletesAndCancels` — schedule, then `close("42", 7, null)` completes; advance past the TTL: `delete("42", 7)` exactly once; no `edit`.
- `closeOfAGoneMessageMakesNoEdit` — `delete` returns `Mono.empty()` (MessageSender already treats "gone" as done): `close` completes, no `edit`.
- `aRefusedCloseDropsOnlyTheCloseButton` — `delete` returns `Mono.error(new MessageUnavailableException(...))`; keyboard rows `[A, B]`, `[close]`, `[C, close, url]` where `url` is `InlineKeyboardButton.builder().text("Site").url("https://example.org").build()`: `close` completes and `edit` receives an `EditMessageReplyMarkup` with chat id `"42"`, message id 7 and rows `[A, B]`, `[C, url]`.
- `aRefusedCloseWithOnlyTheCloseButtonRemovesTheKeyboard` — keyboard `[[close]]`: the edit's `getReplyMarkup()` is `null`.
- `aRefusedCloseWithAnUnknownKeyboardRemovesTheKeyboard` — `close("42", 7, null)` after a refusal: the edit's `getReplyMarkup()` is `null`.
- `anyOtherFailureMakesNoEdit` — `delete` returns `Mono.error(new ChatUnavailableException(...))`: `close` completes, no `edit`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q clean test -Dtest=EphemeralTimersTest`
Expected: compilation failure (`EphemeralTimers` does not exist).

- [ ] **Step 3: Implement `EphemeralTimers`**

- Pending deletes: a `ConcurrentHashMap<String, Disposable>` keyed `chatId + ":" + messageId`. `schedule` = `Mono.delay(ttl, scheduler)` then `messageSender.delete(...)`, `onErrorComplete()`, removing its own entry when it runs; store the handle and, if it is already disposed (it fired synchronously), remove it again with `remove(key, handle)`.
- `close`: `cancel`, then `messageSender.delete(chatId, messageId)`; `onErrorResume(MessageUnavailableException.class, ...)` → `messageSender.edit(EditMessageReplyMarkup.builder().chatId(chatId).messageId(messageId).replyMarkup(withoutClose(keyboard)).build())`; then `onErrorComplete()` for anything else (already logged by `MessageSender`).
- `withoutClose(keyboard)`: `null` for a `null` keyboard; else each row without buttons whose callback data equals `CLOSE_DATA` (a `null` callback data is kept), rows left empty dropped, and `null` when no row is left.
- `shutdown`: dispose every handle and clear the map.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q clean test -Dtest=EphemeralTimersTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/EphemeralTimers.java \
  src/test/java/io/github/baevkir/sessionbot/internal/EphemeralTimersTest.java
git commit -m "feat: timers that delete a message after its TTL, and closing that drops the button when Telegram refuses"
```

---

### Task 2: `EphemeralMessages`, the close label and the beans

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/EphemeralMessages.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/TimedEphemeralMessages.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/i18n/BotLabels.java` (new accessor next to `back`)
- Modify: `src/main/resources/sessionbot-labels.properties`, `sessionbot-labels_uk.properties`, `sessionbot-labels_ru.properties` (after `button.back`)
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java` (next to the `messageSender` bean)
- Modify: `README.md` ("Sending from your own code"), `CHANGELOG.md` (0.3.0 "Added")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TimedEphemeralMessagesTest.java`, `src/test/java/io/github/baevkir/sessionbot/i18n/BotLabelsTest.java`, `src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfigurationTest.java`

**Interfaces:**
- Consumes: Task 1's `EphemeralTimers` (`CLOSE_DATA`, `schedule`, `pendingCount`); `MessageSender.send`.
- Produces:
  - `public interface EphemeralMessages` exactly as the spec's API block (`send`, `sendClosable`, `closeRow`).
  - `public TimedEphemeralMessages(MessageSender messageSender, EphemeralTimers timers, BotLabels labels)`
  - `BotLabels.close()` → `String` (bot-wide locale, key `button.close`)
  - Beans: `@Bean public EphemeralTimers ephemeralTimers(MessageSender messageSender)` (`Schedulers.parallel()`), `@Bean @ConditionalOnMissingBean public EphemeralMessages ephemeralMessages(MessageSender messageSender, EphemeralTimers ephemeralTimers, BotLabels botLabels)`.

- [ ] **Step 1: Write the failing tests**

`TimedEphemeralMessagesTest`: `sender` a Mockito `MessageSender`, `scheduler = VirtualTimeScheduler.create()`, `timers = new EphemeralTimers(sender, scheduler)`, `labels = Fixtures.labels(Locale.forLanguageTag("uk"))`, `ephemeral = new TimedEphemeralMessages(sender, timers, labels)`; `sent = Fixtures.message(42, 500, "sent")`; `sender.send(any())` returns `Mono.just(sent)` unless a test says otherwise.

- `sendEmitsTheMessageAndDeletesItAfterTheTtl` — `send(SendMessage("42","hi"), ofSeconds(5))` emits `sent` and completes; after 4 s no `delete`; after 5 s `delete("42", 500)`.
- `aFailedSendSchedulesNothing` — `sender.send` returns `Mono.error(new TelegramCallException(null, "42", 400, "x", null, null))`: the `Mono` fails with that type; `timers.pendingCount()` 0.
- `nothingIsSentBeforeSubscription` — `sender.send` returns `PublisherProbe.of(Mono.just(sent)).mono()`; call `send(...)` and `sendClosable(...)` without subscribing: the probe `assertWasNotSubscribed()`.
- `aTtlThatIsNotPositiveIsRejected` — `null`, `Duration.ZERO`, `ofSeconds(-1)`: `send` and `sendClosable` each throw `IllegalArgumentException` at the call.
- `sendClosableAddsTheCloseRowLast` — a message whose markup is `InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(buttonA)).build()` (immutable lists): no exception; the `SendMessage` passed to `sender.send` has rows `[A]`, `[close]`, where the close button has text `Закрити` and callback data `sessionbot:close`.
- `sendClosableWithoutMarkupGetsOnlyTheCloseRow` — rows `[close]`.
- `sendClosableTwiceAddsOneCloseRow` — call `sendClosable(message, ttl)` twice on the same `SendMessage` (subscribe both): the last captured message has exactly one close button.
- `sendClosableRejectsAReplyKeyboard` — markup `ReplyKeyboardMarkup.builder().keyboardRow(new KeyboardRow(List.of(new KeyboardButton("x")))).build()`: the `Mono` fails with `IllegalArgumentException`; `sender.send` never called.
- `closeRowUsesTheBotWideCaption` — `closeRow()` is one button, text `Закрити`, callback data `EphemeralTimers.CLOSE_DATA`.

`BotLabelsTest.closeIsTranslated` — `labels(Locale.ENGLISH).close()` is `Close`; `uk` → `Закрити`; `ru` (`Locale.forLanguageTag("ru")`) → `Закрыть`.

`SessionBotAutoConfigurationTest`:
- `registersEphemeralMessages` — `activeRunner`: one `EphemeralMessages`, an instance of `TimedEphemeralMessages`; one `EphemeralTimers`.
- `anEphemeralMessagesOfTheAppWins` — `withBean(EphemeralMessages.class, () -> appEphemeral)`: the context's bean is `appEphemeral`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q clean test -Dtest='TimedEphemeralMessagesTest,BotLabelsTest,SessionBotAutoConfigurationTest'`
Expected: compilation failure.

- [ ] **Step 3: Implement**

- `EphemeralMessages`: the spec's interface and javadoc lines; interface javadoc: each `Mono` is cold, a failed send fails as `MessageSender.send` does, timers live in memory (a restart loses them), the caption is in the bot's own language.
- `TimedEphemeralMessages`: a private `requirePositive(Duration ttl)` throws `IllegalArgumentException` first thing in `send` and `sendClosable`. `send` = `messageSender.send(method)` then `doOnNext` scheduling `timers.schedule(String.valueOf(message.getChatId()), message.getMessageId(), ttl)`. `sendClosable`, inside `Mono.defer`: a non-inline reply markup → `Mono.error(new IllegalArgumentException(...))`; otherwise build a new `InlineKeyboardMarkup` from copies of the existing rows, append `closeRow()` unless a button with `CLOSE_DATA` is already there, `setReplyMarkup` on the message, then `send(message, ttl)`.
- `BotLabels.close()`: `getForUser("button.close", null)`.
- Labels: `button.close=Close` / `Закрити` / `Закрыть`.
- Beans as in Interfaces.
- README, in "Sending from your own code", subsection `### Messages that delete themselves`: `send`/`sendClosable` with the spec's three examples ("What a bot does with it"), the close row usable on any keyboard, timers in memory (a restart loses them; the button still works), the caption in the bot-wide language and its override, the 48-hour limit (past it, closing removes only the button). Add `EphemeralMessages` to the by-type list in "Overriding beans".
- CHANGELOG, 0.3.0 `### Added`: `EphemeralMessages` (send, sendClosable, closeRow; TTL in memory; failed send fails the `Mono`) and the `button.close` label.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q clean test -Dtest='TimedEphemeralMessagesTest,BotLabelsTest,SessionBotAutoConfigurationTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/EphemeralMessages.java \
  src/main/java/io/github/baevkir/sessionbot/internal/TimedEphemeralMessages.java \
  src/main/java/io/github/baevkir/sessionbot/i18n/BotLabels.java \
  src/main/resources/sessionbot-labels.properties src/main/resources/sessionbot-labels_uk.properties \
  src/main/resources/sessionbot-labels_ru.properties \
  src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TimedEphemeralMessagesTest.java \
  src/test/java/io/github/baevkir/sessionbot/i18n/BotLabelsTest.java \
  src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfigurationTest.java \
  README.md CHANGELOG.md
git commit -m "feat: EphemeralMessages sends a message that deletes itself, with an optional close button"
```

---

### Task 3: The close tap is handled before conversations

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java` (constructors ~69-157, `handleUpdates` ~159)
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java` (`telegramUpdateHandler` bean ~130)
- Modify: `README.md` (the Task 2 subsection), `CHANGELOG.md` (0.3.0 "Added"), `CLAUDE.md` ("Core processing flow", step 3)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`

**Interfaces:**
- Consumes: Task 1's `EphemeralTimers` (`CLOSE_DATA`, `close`, `schedule`, `pendingCount`); `new ExecutorMessageSender(MessageExecutor)` from #24.
- Produces: a new public constructor taking the existing twelve arguments plus `EphemeralTimers ephemeralTimers` last; the twelve-argument constructor delegates to it with `new EphemeralTimers(new ExecutorMessageSender(messageExecutor), Schedulers.parallel())`.

- [ ] **Step 1: Write the failing tests** (in `TelegramUpdateHandlerTest`; `close(updateId, messageId)` = `Fixtures.wrap(Fixtures.callbackUpdate(updateId, CHAT_ID, messageId, "sessionbot:close"))`; `deletedIds()` = message ids of every `DeleteMessage` captured from `telegramClient.execute(any(BotApiMethod.class))`)

- `aCloseTapDuringACommandKeepsTheConversation` — updates `/order?buy` (message 100), `close(2, 300)`, `callbackUpdate(3, CHAT_ID, 101, "book")`: the emitted `SendMessage` texts are the product prompt, then `buy:book`; `deletedIds()` contains 300.
- `aCloseTapOutsideACommandDoesNothingElse` — updates `close(1, 300)`: `handleUpdates` emits nothing and completes; `deletedIds()` is `[300]`; no `SendMessage` was executed.
- `aCloseTapNeedsNoAuthorization` — `handler(DENY)`, updates `close(1, 300)`: emits nothing; `deletedIds()` is `[300]`; no `SendMessage` executed.
- `aCloseTapCancelsAPendingDelete` — a handler from the new constructor with `timers = new EphemeralTimers(new ExecutorMessageSender(executor), VirtualTimeScheduler.create())`; `timers.schedule(String.valueOf(CHAT_ID), 300, ofMinutes(5))`; updates `close(1, 300)`: `timers.pendingCount()` is 0.
- `aCloseTapOnAnInaccessibleMessageStillDeletesIt` — the callback's message is an `InaccessibleMessage` for chat `CHAT_ID`, message 300 (build the `Update` as `Fixtures.callbackUpdate` does, then `setMessage` to it): `deletedIds()` is `[300]`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q clean test -Dtest=TelegramUpdateHandlerTest`
Expected: the five new tests fail — the close tap is folded as a bare update (a `/help` `SendMessage` is executed, 300 is never deleted) or the new constructor does not exist (compilation failure until it does).

- [ ] **Step 3: Implement**

- Field `private final EphemeralTimers ephemeralTimers;` set by the new constructor.
- In `handleUpdates`' `concatMap`, before `fold`: when `isCloseTap(update)` return `closeTapped(update).thenReturn(new DispatchOutcome(conversation.get(), List.of()))`.
- `isCloseTap(UpdateWrapper update)`: the raw `update.getUpdate().getCallbackQuery().getData()` equals `EphemeralTimers.CLOSE_DATA` (null-safe).
- `closeTapped(UpdateWrapper update)`: the callback's message (`getCallbackMessage()`); none → `Mono.empty()`; otherwise `ephemeralTimers.close(String.valueOf(message.getChatId()), message.getMessageId(), message instanceof Message accessible && accessible.getReplyMarkup() != null ? accessible.getReplyMarkup() : null)`.
- Auto-configuration: the `telegramUpdateHandler` bean takes `EphemeralTimers ephemeralTimers` and uses the new constructor.
- README (the Task 2 subsection): the close tap never touches an open conversation, needs no authorization, and anyone in a group can close. CHANGELOG `### Added`: one line that the close tap is handled before conversations. CLAUDE.md, "Core processing flow" step 3: a callback with data `sessionbot:close` is closed through `EphemeralTimers` before the fold and leaves the conversation as it was.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q clean test -Dtest='TelegramUpdateHandlerTest,SessionBotAutoConfigurationTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java \
  src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java \
  README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: a close tap is handled before conversations and leaves them as they were"
```

---

### Task 4: Whole build and pull request

- [ ] **Step 1: Run the whole build** — `mvn -B clean verify`; Expected: `BUILD SUCCESS`, more than 400 tests, 0 failures, 0 errors.
- [ ] **Step 2: Check nothing new is untracked** — `git status --short`; Expected: only `?? .claude/` and `?? target/`.
- [ ] **Step 3: Push and open the pull request** — push over SSH (`git@github.com:baevkir/sessionbot-telegram-spring-boot-starter.git feature/ephemeral-messages`), set the upstream, open a PR to `master` with `Closes #25` and a short list of what changed.
- [ ] **Step 4: Merge after green CI** — wait for the `build` check; `gh pr merge --merge`; delete the branch; fast-forward local `master` (allowed in this repo by CLAUDE.local.md).
