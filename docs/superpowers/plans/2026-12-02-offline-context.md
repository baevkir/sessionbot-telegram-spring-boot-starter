# A Context Without a Token — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Without `sessionbot.telegram.token` / `bot-username`, the beans an app injects to talk to Telegram exist in an offline form, so its context starts without mocks.

**Architecture:** Five small offline implementations in `internal`, and `SessionBotOfflineAutoConfiguration`, the exact complement of `SessionBotAutoConfiguration`; the labels beans move to a `SessionBotLabelsConfiguration` both import.

**Tech Stack:** Java 25, Spring Boot 4.1 auto-configuration (`NoneNestedConditions`, `ApplicationContextRunner`), Reactor, Lombok `@Slf4j`, JUnit 5, AssertJ, `OutputCaptureExtension`.

**Spec:** `docs/superpowers/specs/2026-12-02-offline-context-design.md`

> **Amended during execution:** the labels beans stayed on `SessionBotAutoConfiguration` (applications call its bean methods directly); `SessionBotOfflineAutoConfiguration` declares its own, sharing the message-source setup. There is no `SessionBotLabelsConfiguration`. See the spec.

## Global Constraints

- The online wiring is unchanged when both properties are set; bean names and `@ConditionalOnMissingBean` conditions as today.
- Every offline bean is `@ConditionalOnMissingBean` and has the same bean name as its online twin.
- Nothing offline touches the network or buffers without bound.
- Owner's Java rules: members public-first (fields, constructor, lifecycle, public, private, nested types last); no one-letter identifiers (only `i`/`j` in a classic for loop); SLF4J without `ex.getMessage()` beside `ex`; short javadoc.
- Run Maven with `clean` (`mvn -B -q clean test ...`).
- Commits carry no AI attribution trailer; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A token set but `bot-username` missing (or the reverse): offline, never both auto-configurations, never neither.
- An application that declares its own `MessageExecutor`, `MessageSender` or `OutboundMessageBus` without a token keeps it, and the offline beans that depend on the type use the app's (`EphemeralMessages` over the app's `MessageSender`).
- A `@MockitoBean` of `MessageExecutor` / `OutboundMessageBus` in a token-less `@SpringBootTest` (how family-iot tests run today) still works.
- A long-running context without a token: the bus keeps nothing, `EphemeralMessages` schedules nothing.
- An app overriding the labels beans by name (`sessionbotLabelsMessageSource`) or type (`LocaleProvider`, `BotLabels`) after the move: overrides still win, online and offline.

---

### Task 1: Offline implementations

**Files:**
- Create in `src/main/java/io/github/baevkir/sessionbot/internal/`: `OfflineMessageExecutor.java`, `OfflineMessageSender.java`, `OfflineOutboundMessageBus.java`, `OfflineCommandMenuService.java`, `OfflineFileDownloader.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/OfflineBeansTest.java`

**Interfaces:**
- Produces (all `public class`, public no-arg constructor):
  - `OfflineMessageExecutor implements MessageExecutor` — `execute` returns `null`, logs the method at `DEBUG`.
  - `OfflineMessageSender implements MessageSender` — every method returns `Mono.empty()`.
  - `OfflineOutboundMessageBus implements OutboundMessageBus` — `send` logs at `DEBUG` and drops; `messages()` returns `Flux.empty()`.
  - `OfflineCommandMenuService extends CommandMenuService` — `super(null, null)`; `refresh` and `reset` return `Mono.empty()`.
  - `OfflineFileDownloader implements FileDownloader` — `download` returns `Mono.error(new IllegalStateException("sessionbot.telegram.token is not set, so no file can be downloaded"))`.
  - Class javadoc of each: one sentence, "Without a token: ...".

- [ ] **Step 1: Write the failing tests** in `OfflineBeansTest`:

```java
@DisplayName("the offline executor returns null")
@Test
void theOfflineExecutorReturnsNull() {
    assertThat(new OfflineMessageExecutor().execute(SendMessage.builder().chatId("42").text("hi").build())).isNull();
}

@DisplayName("every offline send, edit and delete completes empty")
@Test
void everyOfflineCallCompletesEmpty() {
    var sender = new OfflineMessageSender();
    // StepVerifier...verifyComplete() for: send(text), sendMediaGroup(group), edit(EditMessageText), delete("42", 1),
    // delete("42", List.of(1, 2)), execute(SendChatAction) — each with no element
}

@DisplayName("the offline bus drops what it is sent")
@Test
void theOfflineBusDropsWhatItIsSent() {
    var bus = new OfflineOutboundMessageBus();
    bus.send(SendMessage.builder().chatId("42").text("hi").build());
    StepVerifier.create(bus.messages()).verifyComplete();
}

@DisplayName("the offline menu service completes at once")
@Test
void theOfflineMenuServiceCompletesAtOnce()  // refresh("42", Fixtures.user("tester")) and reset("42"): verifyComplete

@DisplayName("an offline download fails, since there are no bytes to return")
@Test
void anOfflineDownloadFails()  // download("file", 1024): expectError(IllegalStateException.class)
```

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q clean test -Dtest=OfflineBeansTest`
Expected: FAIL — compilation, the five classes do not exist yet.

- [ ] **Step 3: Implement the five classes** as the Interfaces block says.

- [ ] **Step 4: Run them**

Run: `mvn -B -q clean test -Dtest=OfflineBeansTest`
Expected: PASS, 5 tests.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/Offline*.java src/test/java/io/github/baevkir/sessionbot/internal/OfflineBeansTest.java
git commit -m "feat: offline executor, sender, bus, menu service and downloader that send nothing"
```

### Task 2: `SessionBotOfflineAutoConfiguration`

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotOfflineAutoConfiguration.java`, `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotLabelsConfiguration.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java` (move out the labels beans, `@Import` the labels configuration, class javadoc points to the offline twin)
- Modify: `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` (add the offline class)
- Test: `src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotOfflineAutoConfigurationTest.java`
- Docs: `README.md`, `CHANGELOG.md`, `CLAUDE.md`

**Interfaces:**
- Consumes: the Task 1 classes.
- Produces:
  - `@AutoConfiguration @Conditional(SessionBotOfflineAutoConfiguration.TelegramNotConfigured.class) @EnableConfigurationProperties(SessionBotProperties.class) @Import(SessionBotLabelsConfiguration.class) public class SessionBotOfflineAutoConfiguration`, with nested `static class TelegramNotConfigured extends NoneNestedConditions` (`ConfigurationPhase.PARSE_CONFIGURATION`) holding one nested class annotated `@ConditionalOnProperty(value = {"token", "bot-username"}, prefix = "sessionbot.telegram")`.
  - Its constructor logs once: `log.warn("sessionbot.telegram.token or bot-username is not set: the bot is not started and nothing is sent to Telegram")`.
  - Beans, each `@ConditionalOnMissingBean`: `messageExecutor`, `messageSender`, `ephemeralMessages` (`TimedEphemeralMessages` over `MessageSender`, `EphemeralTimers`, `BotLabels`), `outboundMessageBus`, `commandMenuService`, `fileDownloader`; plus `ephemeralTimers` (`new EphemeralTimers(messageSender, Schedulers.parallel())`, not conditional, as online).
  - `@Configuration(proxyBeanMethods = false) class SessionBotLabelsConfiguration` (package-private): the three labels bean methods moved verbatim from `SessionBotAutoConfiguration` (`sessionbotLabelsMessageSource`, `localeProvider`, `botLabels`), same conditions.

- [ ] **Step 1: Write the failing tests** in `SessionBotOfflineAutoConfigurationTest` (`@ExtendWith(OutputCaptureExtension.class)`), runner `new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SessionBotAutoConfiguration.class, SessionBotOfflineAutoConfiguration.class))`:

```java
@DisplayName("without a token the offline beans start, and nothing that talks to Telegram")
@Test
void withoutATokenTheOfflineBeansStart() {
    runner.run(context -> {
        assertThat(context).hasNotFailed();
        assertThat(context.getBean(MessageExecutor.class)).isInstanceOf(OfflineMessageExecutor.class);
        assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
        assertThat(context.getBean(EphemeralMessages.class)).isInstanceOf(TimedEphemeralMessages.class);
        assertThat(context.getBean(OutboundMessageBus.class)).isInstanceOf(OfflineOutboundMessageBus.class);
        assertThat(context.getBean(CommandMenuService.class)).isInstanceOf(OfflineCommandMenuService.class);
        assertThat(context.getBean(FileDownloader.class)).isInstanceOf(OfflineFileDownloader.class);
        assertThat(context).hasSingleBean(BotLabels.class);
        assertThat(context).doesNotHaveBean(TelegramClient.class);
        assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
        assertThat(context).doesNotHaveBean(TelegramBotsLongPollingApplication.class);
    });
}

@DisplayName("a token without a bot username is offline too")
@Test
void aTokenWithoutABotUsernameIsOffline()  // withPropertyValues("sessionbot.telegram.token=test-token"): MessageSender is OfflineMessageSender, no CommandsSessionBot

@DisplayName("with both properties no offline bean starts")
@Test
void withBothPropertiesNoOfflineBeanStarts()  // token + bot-username, mocked TelegramClient and TelegramBotsLongPollingApplication beans
                                              // as in SessionBotAutoConfigurationTest.activeRunner: MessageSender is ExecutorMessageSender,
                                              // OutboundMessageBus is SinkOutboundMessageBus, one CommandsSessionBot, one BotLabels

@DisplayName("an app's own executor wins offline")
@Test
void anAppsOwnExecutorWinsOffline()  // withBean(MessageExecutor.class, () -> custom): getBean(MessageExecutor.class) isSameAs custom

@DisplayName("the offline close row carries the close caption")
@Test
void theOfflineCloseRowCarriesTheCaption()  // getBean(EphemeralMessages.class).closeRow(): one button, callbackData EphemeralTimers.CLOSE_DATA, text not blank

@DisplayName("an offline context warns that nothing is sent")
@Test
void anOfflineContextWarns(CapturedOutput output)  // runner.run(...): output contains "nothing is sent to Telegram"
```

- [ ] **Step 2: Watch them fail on behaviour**

Create `SessionBotOfflineAutoConfiguration` with its condition, annotations and no beans yet, so the test compiles.
Run: `mvn -B -q clean test -Dtest=SessionBotOfflineAutoConfigurationTest`
Expected: FAIL in every test but `withBothPropertiesNoOfflineBeanStarts` (no offline bean, no warning).

- [ ] **Step 3: Implement**: the labels move, the offline beans and warning, the imports file entry.

- [ ] **Step 4: Run the auto-configuration tests**

Run: `mvn -B -q clean test -Dtest='SessionBotOfflineAutoConfigurationTest,SessionBotAutoConfigurationTest'`
Expected: PASS.

- [ ] **Step 5: Docs**

README, a section `## Without a token` right before `## Configuration reference`:

```markdown
## Without a token

Without `sessionbot.telegram.token` and `bot-username` the bot does not start, but the beans an application
injects to talk to Telegram still exist, so a test or a local run starts without mocking them. Nothing
reaches Telegram, and a warning at startup says so:

- `MessageSender` and `EphemeralMessages` complete every call empty;
- `MessageExecutor.execute` returns `null`;
- `OutboundMessageBus` drops what it is sent;
- `CommandMenuService` completes at once;
- `FileDownloader.download` fails with an `IllegalStateException`.

Commands are not dispatched. To check what a test sends, declare or mock your own `MessageSender` (or
`MessageExecutor`): yours wins, as it does with a token.
```

CHANGELOG 0.3.0 → Added, last bullet: **A context without a token starts.** Without
`sessionbot.telegram.token` and `bot-username` the bot still does not start, but `MessageExecutor`,
`MessageSender`, `EphemeralMessages`, `OutboundMessageBus`, `CommandMenuService` and `FileDownloader`
exist in an offline form that sends nothing, so a test no longer mocks them; a warning at startup says
the bot is offline. An application's own beans win, as before.

CLAUDE.md, "How it wires up", after the `sessionbot.telegram.*` snippet: Without them,
`SessionBotOfflineAutoConfiguration` applies instead (the exact complement): offline `MessageExecutor`,
`MessageSender`, `EphemeralMessages`, `OutboundMessageBus`, `CommandMenuService` and `FileDownloader` that
send nothing, so an app's context (a test, a local run) starts; it logs a WARN. No commands are dispatched.
The labels beans live in `SessionBotLabelsConfiguration`, imported by both.

- [ ] **Step 6: Full suite and commit**

Run: `mvn -B -q clean test`
Expected: PASS, 448 tests (437 + 5 + 6), 0 failures.

```bash
git add src/main/java/io/github/baevkir/sessionbot/autoconfigure src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotOfflineAutoConfigurationTest.java README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: a context without a token starts with offline beans that send nothing"
```
