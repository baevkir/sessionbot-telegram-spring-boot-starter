# Group conversations per member (#90) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** In a group, a conversation belongs to the member who started it. Typed answers are replies to that member's
prompts, chatter never reaches the bot's conversations or `/help`, and a conversation's prompts are deleted however it
ends. Private chats are unchanged.

**Architecture:** Chats keep one queue each. The fold state in `TelegramUpdateHandler.handleUpdates` becomes a
`ChatConversations`, a conversation per member. In a group, each update is first routed by `GroupChats.route`: open,
continue, bare, someone else's, stale, ignore, or elsewhere. The handler owns a group conversation's lifetime: expiry,
per-member failure, and prompt clean-up. `DispatcherBotCommand` keeps cleaning up only private chats.

**Tech Stack:** Java 25, Spring Boot 4, Project Reactor, telegrambots 10.4.0, JUnit 5, AssertJ, Mockito, StepVerifier.

**Spec:** `docs/superpowers/specs/2026-12-06-group-conversations-design.md`

## Global Constraints

- **Private chats behave exactly as today.** Every existing test stays green unchanged.
- **Group** means chat type `group` or `supergroup`.
- **No new configuration properties.** Public API additions are:
  - `BotLabels.notYours`;
  - `CommandsFactory.knows`;
  - `HelpCommand.getLabels`;
  - a `TelegramUpdateHandler` constructor and a `handleUpdates` overload.
- **New label key `conversation.notYours`:**
  - en: `This question is for another member`
  - uk: `Це питання для іншого учасника`
  - ru: `Этот вопрос для другого участника`
- **Stale taps** reuse `action.stale` (`BotLabels.staleAction`).
- **Build:** the build fails on any javac warning. Use only current telegrambots API.
- **Java style:**
  - class members public-first, nested types last;
  - no one-letter identifiers (except `i`/`j` loop indexes);
  - short javadoc;
  - SLF4J without `ex.getMessage()` next to `ex`;
  - lines ≤ 120 characters;
  - `getFirst()`/`getLast()`.
- **Tests:** always `mvn -B -q clean test …`. Stale Lombok classes break incremental builds.
- **Commits:** no AI attribution. Never stage `target/`, `.idea/`, `.DS_Store` or `.claude/`.

## Review Focus

1. **A tap whose ref cannot be built.** For example, a message with `receiverUser` but no ephemeral id makes
   `TappedMessages.refOf` throw. In a group it must count as "no owner" and never end the chat's stream. Covered by a
   test in Task 3.
2. **Two members tap the same card's command button.** Each gets their own conversation. Covered by a test in Task 3.
3. **The bot's username in another case** in `reply_to_message.from` (`testbot` against `TestBot`) is still a reply to
   the bot. Covered by a test in Task 1.
4. **A service message in a group** (`new_chat_members`) gets no `/help` and reaches only the `UpdateHandler`s. Covered
   by a test in Task 3.
5. **Telegram refuses a prompt delete** (no rights, too old). It is logged, and other members' conversations go on.
   Covered by a test in Task 6.

---

### Task 1: Group facts and the per-member conversation store

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ChatConversations.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java`
- Create: `src/test/java/io/github/baevkir/sessionbot/fixtures/AdjustableClock.java`
- Test: create `src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java`, create
  `src/test/java/io/github/baevkir/sessionbot/internal/ChatConversationsTest.java`, modify
  `src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java`

**Interfaces:**
- Produces, in package-private `final class GroupChats` (static helpers only):
  - `static boolean isGroup(String chatType)`: `group` or `supergroup`; `null` gives false.
  - `static boolean repliesToBot(Message message, String botUsername)`: true when `reply_to_message.from` is a bot
    whose username equals `botUsername`, ignoring case. A `null` `botUsername` gives false.
  - `static boolean addressed(Message message, String botUsername)`: the text starts with `/`, or the message
    `repliesToBot`.
- Produces, in package-private `final class ChatConversations`. It has no locking: a chat is folded one update at a
  time.
  - `ChatConversations(Clock clock, Duration idleTtl)`
  - `ConversationState of(User member)`: the member's latest context, else `ConversationState.empty()`. Keyed by user
    id; a `null` member is a key of its own.
  - `void put(User member, ConversationState conversation)`: stores it and the member's activity time,
    `clock.instant()`.
  - `void remove(User member)`
  - `Optional<ConversationState> askedBy(MessageRef prompt)`: the open conversation, of any member, with that prompt.
  - `List<ConversationState> expire()`: removes the open conversations whose member was last active more than
    `idleTtl` ago, and returns them.
  - `List<ConversationState> open()`: every open conversation.
- Produces, in `ConversationState`:
  - `public boolean inGroup()`: from the opening update's chat type.
  - `public boolean isOpen()`: `hasCommand() && state != close`.
  - `public boolean asked(MessageRef prompt)`: whether a question message's ref equals `prompt`. A question whose ref
    cannot be built (`MessageRef.of` throws `IllegalArgumentException`) never matches.
- Produces, in `Fixtures`:
  - `GROUP_ID = -1004242L`, `BOT_USERNAME = "TestBot"`;
  - `alice()` = `user(7L, "alice")`, `bob()` = `user(8L, "bob")`;
  - `bot()`: id `4200`, `isBot(true)`, username `BOT_USERNAME`;
  - `groupMessage(int messageId, User from, String text)`: a supergroup `GROUP_ID` message;
  - `groupMessageUpdate(int updateId, int messageId, User from, String text)`;
  - `groupReplyUpdate(int updateId, int messageId, User from, String text, int repliedToMessageId)`: the replied-to
    message is `groupMessage(repliedToMessageId, bot(), "prompt")`;
  - `groupTapUpdate(int updateId, int tappedMessageId, User from, String data)`: callback id `"cb-" + updateId`, and
    the tapped message is from `bot()`.
- Produces `AdjustableClock extends Clock`: `AdjustableClock(Instant start)`, `void advance(Duration by)`, zone UTC.

- [ ] **Step 1: Write the failing tests**

```java
// GroupChatsTest
@Test void groupsAreGroupAndSupergroup() {
    assertThat(GroupChats.isGroup("group")).isTrue();
    assertThat(GroupChats.isGroup("supergroup")).isTrue();
    assertThat(GroupChats.isGroup("private")).isFalse();
    assertThat(GroupChats.isGroup("channel")).isFalse();
    assertThat(GroupChats.isGroup(null)).isFalse();
}
@Test void aReplyToTheBotMatchesItsUsernameInAnyCase() {   // Review Focus 3
    var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();
    reply.getReplyToMessage().getFrom().setUserName("testbot");
    assertThat(GroupChats.repliesToBot(reply, "TestBot")).isTrue();
}
@Test void aReplyToAHumanNamedLikeTheBotIsNoReplyToIt() {
    var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();
    reply.getReplyToMessage().getFrom().setIsBot(false);
    assertThat(GroupChats.repliesToBot(reply, "TestBot")).isFalse();
}
@Test void withoutABotUsernameNothingRepliesToTheBot() {
    var reply = Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "book", 500).getMessage();
    assertThat(GroupChats.repliesToBot(reply, null)).isFalse();
}
@Test void commandsAndRepliesToTheBotAreAddressed() {
    assertThat(GroupChats.addressed(Fixtures.groupMessage(100, Fixtures.alice(), "/order"), "TestBot")).isTrue();
    assertThat(GroupChats.addressed(Fixtures.groupMessage(100, Fixtures.alice(), "lol"), "TestBot")).isFalse();
    assertThat(GroupChats.addressed(
        Fixtures.groupReplyUpdate(1, 101, Fixtures.alice(), "hi", 600).getMessage(), "TestBot")).isTrue();
}

// ChatConversationsTest: clock = new AdjustableClock(Instant.parse("2026-12-06T10:00:00Z")),
// conversations = new ChatConversations(clock, Duration.ofMinutes(30));
// open(alice) = ConversationState.forCommand(wrap(groupMessageUpdate(1, 100, alice(), "/order?buy"))).startProgress()
//   with addQuestionMessage(groupMessage(500, bot(), "product?"))
@Test void aMemberWithoutAConversationGetsAnEmptyOne()   // of(bob()).getCommand() == null, !of(bob()).isOpen()
@Test void eachMemberHasTheirOwnConversation()          // put alice and bob; of(alice()) is alice's, of(bob()) is bob's
@Test void aPromptIsTracedToTheOpenConversationThatAsked() {
    // askedBy(MessageRef.chat(String.valueOf(GROUP_ID), 500)) contains alice's;
    // askedBy(chat(..., 777)) is empty; after alice's conversation.close(), askedBy(chat(..., 500)) is empty
}
@Test void aConversationIdleLongerThanTheTtlExpires() {
    // put alice; clock.advance(31m); put bob (open too); expire() containsExactly alice's;
    // of(alice()).isOpen() is false afterwards; of(bob()).isOpen() is true
}
@Test void openListsOnlyOpenCommandConversations()       // a bare context and a closed one are not listed

// ConversationStateTest
@Test void aSupergroupCommandIsInAGroup()   // forCommand(groupMessageUpdate(... "/order")) .inGroup() true;
                                            // forCommand(messageUpdate(... "/order")) .inGroup() false
@Test void aQuestionIsMatchedByItsRef()     // asked(chat(GROUP, 500)) true, asked(chat(GROUP, 501)) false
@Test void aQuestionWithoutARefNeverMatches() // question = message with receiverUser set and no ephemeral id:
                                              // asked(anything) is false and does not throw
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest='GroupChatsTest,ChatConversationsTest,ConversationStateTest'`
Expected: compilation fails. `GroupChats`, `ChatConversations`, `AdjustableClock` and the new fixtures do not exist
yet.

- [ ] **Step 3: Implement the fixtures, `GroupChats`, `ChatConversations` and the three `ConversationState` methods**

`ChatConversations` keeps a `HashMap<Long, Entry>`, where `Entry` is a private record of the conversation and its
last-active `Instant`, kept at the bottom of the class.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: the Step 2 command.
Expected: BUILD SUCCESS, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/{GroupChats,ChatConversations,ConversationState}.java \
  src/test/java/io/github/baevkir/sessionbot/fixtures/{Fixtures,AdjustableClock}.java \
  src/test/java/io/github/baevkir/sessionbot/internal/{GroupChatsTest,ChatConversationsTest,ConversationStateTest}.java
git commit -m "feat: group facts and a conversation per member (#90)"
```

---

### Task 2: Conversations per member in the handler

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/HelpCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java`
- Test: create `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerGroupTest.java`

**Interfaces:**
- Consumes: `ChatConversations`, `GroupChats.isGroup`, `ConversationState.isOpen` and the group fixtures (Task 1).
- Produces:
  - `public static final Duration DEFAULT_CHAT_IDLE_TTL = Duration.ofMinutes(30)` on `TelegramUpdateHandler`.
  - A new full constructor: the 16 parameters of today's last one, then
    `BotLabels labels, Duration chatIdleTtl, Clock clock`. Today's 16-parameter constructor delegates to it with
    `commandsFactory.getHelpCommand().getLabels()`, `DEFAULT_CHAT_IDLE_TTL` and `Clock.systemUTC()`.
  - `public BotLabels getLabels()` on `HelpCommand`.
  - The auto-configuration passes the `BotLabels` bean, `properties.getChatIdleTtl()` and `Clock.systemUTC()`.
- Behaviour:
  - **Private chat.** `handleUpdates` folds each update into `conversations.of(member)` and stores the result with
    `put`, where member = `update.getFrom()`. A routed command is stored the same way. The stream ends, as today,
    once the member's conversation is closed.
  - **Group.** The same fold, with two differences:
    - the stream never ends because a conversation closed;
    - after a dispatch, a member conversation that is `close`d is `remove`d.
  - `DispatchOutcome` becomes `record DispatchOutcome(boolean endsStream, List<PartialBotApiMethod<?>> results)`.

**Test setup** (`TelegramUpdateHandlerGroupTest`):
- Build the commands as in `TelegramUpdateHandlerTest.setUp`: `OrderCommand` and `EchoCommand` through
  `FixtureCommandConfig`.
- The `TelegramClient` mock answers each `SendMessage` with `Fixtures.groupMessage(nextId++, Fixtures.bot(), text)`,
  with ids starting at 500, and anything else with `Boolean.TRUE`.
- `handler()` uses the new constructor with:
  - `botUsername` `"TestBot"`;
  - `Fixtures.labels(Locale.ENGLISH)`;
  - a TTL of 30 minutes;
  - a shared `AdjustableClock`.
- Copy the `texts(...)` helper from `TelegramUpdateHandlerTest`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void twoMembersRunTheSameCommandAtOnce() {
    var updates = Flux.just(
        wrap(groupMessageUpdate(1, 100, alice(), "/order?buy")),   // prompt 500
        wrap(groupMessageUpdate(2, 101, bob(), "/order?buy")),     // prompt 501
        wrap(groupReplyUpdate(3, 102, alice(), "book", 500)),
        wrap(groupReplyUpdate(4, 103, bob(), "pen", 501)));
    StepVerifier.create(texts(handler().handleUpdates(updates)))
        .expectNextMatches(text -> text.contains("product"))
        .expectNextMatches(text -> text.contains("product"))
        .expectNext("buy:book", "buy:pen")
        .verifyComplete();
}
@Test void aClosedConversationDoesNotEndTheGroupsStream() {
    // alice "/order?buy&book", bob "/order?buy&pen" -> expectNext("buy:book", "buy:pen").verifyComplete()
}
@Test void aMembersNewCommandReplacesOnlyTheirOwnConversation() {
    // alice "/order?buy" (500), bob "/order?qty" (501), bob "/order?buy" (502),
    // alice reply to 500 "book" -> the last text is "buy:book"
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest=TelegramUpdateHandlerGroupTest`
Expected: compilation fails, since the new constructor does not exist yet. Once it compiles, the tests still fail:
bob's command replaces alice's conversation, and the first close ends the stream.

- [ ] **Step 3: Implement the constructor, `getLabels`, the auto-configuration wiring and the per-member fold**

- [ ] **Step 4: Run the group tests, then the whole handler family, and confirm they pass**

Run: `mvn -B -q clean test -Dtest='TelegramUpdateHandler*Test,CommandsSessionBotTest,SessionBotAutoConfigurationTest'`
Expected: BUILD SUCCESS. The private-chat tests are unchanged and green.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/{TelegramUpdateHandler,HelpCommand}.java \
  src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerGroupTest.java
git commit -m "feat: a conversation per member in group chats (#90)"
```

---

### Task 3: Route a group's updates

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsFactory.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/i18n/BotLabels.java`
- Modify: `src/main/resources/sessionbot-labels.properties`, `sessionbot-labels_uk.properties`,
  `sessionbot-labels_ru.properties`
- Test: `GroupChatsTest`, `TelegramUpdateHandlerGroupTest`

**Interfaces:**
- Consumes: Tasks 1 and 2.
- Produces:
  - In `GroupChats`: `enum Route { OPEN, CONTINUE, BARE, NOT_YOURS, STALE, IGNORE, ELSEWHERE }`, the last member of
    the class.
  - `static Route route(UpdateWrapper update, ChatConversations conversations, String botUsername,
    Predicate<String> knownCommand)`.
  - `public final boolean knows(String commandName)` on `CommandsFactory`: `/help`'s id, a registered command, or an
    action.
  - `public String notYours(CommandContext ctx)` on `BotLabels`, key `conversation.notYours`.
- `route` follows the spec's tables in order:
  - **For a tap.** The tapped ref is `TappedMessages.refOf(update)`; an `IllegalArgumentException` from it means "no
    ref". The owner is `conversations.askedBy(ref)`.
    1. Owned by another member gives `NOT_YOURS`.
    2. `update.isCommand()` gives `OPEN`.
    3. Owned by the tapper gives `CONTINUE`.
    4. Otherwise `STALE`.
  - **For a message.**
    1. A command gives `OPEN`, unless it has no addressee and `!knownCommand.test(command)`, which gives `IGNORE`.
    2. A reply to a prompt gives `CONTINUE` when the prompt is the sender's and `IGNORE` when it is another member's.
       The replied-to ref is `MessageRef.chat(chatId, replyTo.getMessageId())`.
    3. `repliesToBot` gives `BARE`.
    4. Otherwise `ELSEWHERE`.
- What the handler does with each route in a group:
  - `OPEN` and `CONTINUE`: the Task 2 fold.
  - `BARE`: dispatch `ConversationState.forBareUpdate(update)` without storing it. A routed command it opens is
    stored for the member.
  - `NOT_YOURS` and `STALE`: execute one `AnswerCallbackQuery`, with the update's callback id and
    `labels.notYours(…)` or `labels.staleAction(…)`, through `executed(…)` so that it claims the tap. The context for
    the locale is `CommandContext.of(update.getUpdate())`.
  - `IGNORE`: nothing, logged at DEBUG.
  - `ELSEWHERE`: `dispatchOther(update)`.
- `wants(update)`: a group message that is not `GroupChats.addressed` is wanted only when an `UpdateHandler`
  supports it.

- [ ] **Step 1: Write the failing tests**

```java
// GroupChatsTest: the route table. In each test: alice's /order?buy is open with prompt 500, bob's with prompt 501;
// botUsername "TestBot"; knownCommand = Set.of("order", "help")::contains
@Test void aTapOnAnotherMembersPromptIsNotYours()          // alice taps 501 with "?x" and with "/order?buy" -> NOT_YOURS
@Test void aCommandTapElsewhereOpensAConversation()       // alice taps 600 "/order?buy" -> OPEN
@Test void aTapOnTheTappersOwnPromptContinues()           // alice taps 500 "?x" -> CONTINUE
@Test void anAnswerTapNobodyAskedForIsStale()             // alice taps 600 "?x" -> STALE
@Test void aTapWhoseRefCannotBeBuiltIsStale()             // Review Focus 1: the tapped message has receiverUser and
                                                          // no ephemeral id; "?x" -> STALE, no exception
@Test void aKnownCommandOpensAndAnUnknownOneForNoBotIsIgnored()
    // "/order?buy" -> OPEN; "/nosuch" -> IGNORE; "/nosuch@TestBot" -> OPEN
@Test void aReplyToTheMembersPromptContinuesAndToAnothersIsIgnored()  // reply to 500 -> CONTINUE, to 501 -> IGNORE
@Test void aReplyToAnyOtherBotMessageIsBare()             // reply to 600 -> BARE
@Test void chatterAndServiceMessagesGoElsewhere()         // "lol" -> ELSEWHERE; new_chat_members=[bob()] -> ELSEWHERE

// TelegramUpdateHandlerGroupTest
@Test void aTapOnAnotherMembersPromptIsAnsweredAndChangesNothing() {
    // alice "/order?size" (prompt 500 with Small/Medium); bob taps 500 with CommandBuilder.create().addAnswer("m").build();
    // alice taps 500 with the same data
    // texts: prompt, "size:m"; tapAnswers() contains one answer with text "This question is for another member"
}
@Test void anOutOfDateAnswerTapGetsTheStaleToastAndNoHelp() // bob taps 777 "?m": the toast is "This button is out of
                                                            // date", and no SendMessage is executed
@Test void chatterIsNeitherAnAnswerNorHelp()     // alice "/order?buy" (500), alice "lol", alice reply 500 "book"
                                                 // -> texts: prompt, "buy:book"
@Test void chatterReachesOnlyTheUpdateHandlers() // an UpdateHandler supporting messages records "lol"; no /help text
@Test void aServiceMessageGetsNoHelp()           // Review Focus 4: new_chat_members -> no SendMessage executed
@Test void theBotDoesNotWantChatterNoHandlerTakes() {
    // handler().wants(groupMessageUpdate(1, 100, alice(), "lol")) is false;
    // with a supporting UpdateHandler it is true; "/order", and a reply to the bot, are wanted;
    // a private plain-text messageUpdate is still wanted
}
@Test void anUnknownCommandForNoBotIsIgnored()   // "/nosuch" -> no texts; "/nosuch@TestBot" -> the help text
@Test void aReplyToAnotherBotMessageIsBareAndKeepsTheConversation() {
    // a TextHandler supports "hello" and answers "hi there"; alice "/order?buy" (500),
    // alice reply to 600 "hello", alice reply to 500 "book" -> texts: prompt, "hi there", "buy:book"
}
@Test void twoMembersOpeningTheSameCardGetTheirOwnConversations() {
    // Review Focus 2: alice taps 600 "/order?buy" (prompt 500); bob taps 600 "/order?buy" (prompt 501);
    // alice reply to 500 "book", bob reply to 501 "pen" -> results "buy:book", "buy:pen"
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest='GroupChatsTest,TelegramUpdateHandlerGroupTest'`
Expected: compilation fails, since `GroupChats.Route`, `route`, `BotLabels.notYours` and `CommandsFactory.knows` are
missing.

- [ ] **Step 3: Implement `knows`, `notYours` and the three label lines, `route`, the handler's group dispatch and
  `wants`**

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `mvn -B -q clean test -Dtest='GroupChatsTest,TelegramUpdateHandler*Test,CommandsFactoryTest,BotLabelsTest'`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/{GroupChats,TelegramUpdateHandler,CommandsFactory}.java \
  src/main/java/io/github/baevkir/sessionbot/i18n/BotLabels.java src/main/resources/sessionbot-labels*.properties \
  src/test/java/io/github/baevkir/sessionbot/internal/{GroupChatsTest,TelegramUpdateHandlerGroupTest}.java
git commit -m "feat: route a group's updates to their member's conversation (#90)"
```

---

### Task 4: The default guard denial stays quiet for a command meant for no bot

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/HelpGuardDeniedHandler.java`
- Test: create `src/test/java/io/github/baevkir/sessionbot/internal/HelpGuardDeniedHandlerTest.java`

**Interfaces:**
- Consumes: `GroupChats.isGroup`.
- Behaviour: `onDenied(context)` emits nothing when the opening update is a typed message (`hasMessage()`) in a group
  and has no addressee. Otherwise it renders `/help` as today, which covers taps and private chats.

- [ ] **Step 1: Write the failing tests**

```java
// helpCommand = new HelpCommand(List.of(), Fixtures.labels(Locale.ENGLISH)); denied = new HelpGuardDeniedHandler(helpCommand)
@Test void aDeniedCommandForNoBotInAGroupGetsNothing()   // forCommand(groupMessageUpdate(1, 100, alice(), "/secret"))
                                                         // -> StepVerifier: verifyComplete with no element
@Test void aDeniedCommandForThisBotInAGroupGetsHelp()    // "/secret@TestBot" -> one SendMessage
@Test void aDeniedCommandInAPrivateChatGetsHelp()        // messageUpdate(... "/secret") -> one SendMessage
@Test void aDeniedTapInAGroupGetsHelp()                  // groupTapUpdate(1, 600, alice(), "/secret") -> one SendMessage
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest=HelpGuardDeniedHandlerTest`
Expected: `aDeniedCommandForNoBotInAGroupGetsNothing` fails because it gets a SendMessage. The other three pass.

- [ ] **Step 3: Implement the quiet branch**

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `mvn -B -q clean test -Dtest='HelpGuardDeniedHandlerTest,TelegramUpdateHandlerGuardTest'`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/HelpGuardDeniedHandler.java \
  src/test/java/io/github/baevkir/sessionbot/internal/HelpGuardDeniedHandlerTest.java
git commit -m "feat: the default guard denial is quiet for a group command meant for no bot (#90)"
```

---

### Task 5: Prompts in a group open the reply field for their member

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java` (`dispatchCommand`)
- Test: `GroupChatsTest`, `TelegramUpdateHandlerGroupTest`

**Interfaces:**
- Produces `static void asGroupPrompt(SendMessage prompt, ConversationState conversation)` in `GroupChats`. A prompt
  with `ephemeralMessageParameters` (#80) is left alone. Otherwise it sets only what the prompt leaves unset:
  - **`replyMarkup`:** when it is `null`, `ForceReplyKeyboard.builder().forceReply(true).selective(true).build()`.
  - **The reply target:** when both `replyParameters` and `replyToMessageId` are `null`,
    `ReplyParameters.builder().messageId(id).allowSendingWithoutReply(true).build()`. Here `id` is the member's latest
    message in the conversation: the last update with a message id, else the opening update's message id. When there
    is none, nothing is set.
- In `dispatchCommand`, just before `executeResult(message)`, the handler calls `asGroupPrompt` when all of these hold:
  - `context.inGroup()`;
  - the context's state is `progress`;
  - `message instanceof SendMessage`.

- [ ] **Step 1: Write the failing tests**

```java
// GroupChatsTest
@Test void aPromptWithoutMarkupForcesAReplyFromItsMember() {
    // conversation = forCommand(groupMessageUpdate(1, 100, alice(), "/order?buy"))
    // prompt = SendMessage text "product?"; asGroupPrompt(prompt, conversation)
    // replyMarkup is a ForceReplyKeyboard: getForceReply() true, getSelective() true
    // replyParameters.getMessageId() == 100, getAllowSendingWithoutReply() true
}
@Test void thePromptRepliesToTheMembersLatestMessage()  // after addUpdate(groupReplyUpdate(2, 103, alice(), "x", 500)),
                                                        // messageId == 103
@Test void aConversationOpenedByATapHasNoReplyTarget()  // forCommand(groupTapUpdate(1, 600, alice(), "/order?buy")):
                                                        // ForceReply set, replyParameters null
@Test void aPromptKeepsItsOwnKeyboardAndReplyTarget()   // an InlineKeyboardMarkup and a replyToMessageId 42 stay as
                                                        // they are; replyParameters stays null
@Test void anEphemeralPromptIsLeftAlone()               // with ephemeralMessageParameters(receiverUserId 7): markup and
                                                        // reply target stay null

// TelegramUpdateHandlerGroupTest
@Test void aGroupPromptIsSentAsAReplyWithForceReply()    // capture the SendMessage executed for alice "/order?buy":
                                                         // ForceReply selective, replies to 100
@Test void aPrivatePromptIsSentAsToday()                 // messageUpdate(1, CHAT_ID, 100, "/order?buy"): replyMarkup
                                                         // null, replyParameters null
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest='GroupChatsTest,TelegramUpdateHandlerGroupTest'`
Expected: compilation fails, since `asGroupPrompt` is missing.

- [ ] **Step 3: Implement `asGroupPrompt` and its call in `dispatchCommand`**

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `mvn -B -q clean test -Dtest='GroupChatsTest,TelegramUpdateHandler*Test'`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/{GroupChats,TelegramUpdateHandler}.java \
  src/test/java/io/github/baevkir/sessionbot/internal/{GroupChatsTest,TelegramUpdateHandlerGroupTest}.java
git commit -m "feat: a group prompt opens the reply field for its member (#90)"
```

---

### Task 6: A group conversation's lifetime and clean-up

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsSessionBot.java` (`handleChat`)
- Test: `TelegramUpdateHandlerGroupTest`, `CommandsSessionBotTest`

**Interfaces:**
- Produces `public Flux<PartialBotApiMethod<?>> handleUpdates(Flux<UpdateWrapper> updates,
  Function<Throwable, Publisher<? extends PartialBotApiMethod<?>>> memberFailed)`. The one-argument
  `handleUpdates(updates)` delegates to it with `Flux::error`, which keeps today's behaviour.
  `CommandsSessionBot.handleChat` passes `errorHandler::handle`.
- Produces `static List<BotApiMethod<Boolean>> promptDeletes(ConversationState conversation)` in `GroupChats`: the
  delete of each question message's `MessageRef`. A question whose ref cannot be built is skipped with a WARN.
- In a group, the handler executes `promptDeletes` with `executeResult`, one by one, so that a refusal is only logged:
  1. **Before routing:** for each conversation from `conversations.expire()`.
  2. **On `OPEN`:** for the member's previous conversation when it `isOpen()`. Likewise when a `BARE` text's routed
     command replaces it.
  3. **After a dispatch:** when the member's stored conversation is now closed, just before it is removed. This
     covers completion, `/help`, an unknown command and a guard denial.
  4. **When a dispatch fails:** for the member's stored conversation, if the failed context is that one, before it
     is removed. The failure is logged at WARN, and its answer is `executed(memberFailed.apply(error))`. The chat's
     stream goes on.
  5. **When the chat's stream completes** (upstream completion only, not cancel): for every `conversations.open()`
     that is `inGroup()`. These run on `Schedulers.boundedElastic()`, since the completion may come on a timer thread.
- `DispatcherBotCommand.conversationMessages` returns nothing for a conversation that is `inGroup()`. The handler
  owns a group's clean-up.

- [ ] **Step 1: Write the failing tests**

```java
// TelegramUpdateHandlerGroupTest; deletedIds() = the message ids of every DeleteMessage executed on the client
@Test void aCompletedConversationDeletesOnlyItsPromptsOnce() {
    // alice "/order?buy" (100 -> prompt 500), alice reply 101 to 500 "book"
    // deletedIds() containsExactly 500: not 100, not 101
}
@Test void aReplacedConversationLosesItsPrompts()   // alice "/order?buy" (500), bob "/order?buy" (501),
                                                    // alice "/order?qty" (502) -> deletedIds() containsExactly 500
@Test void aFailedDispatchEndsOnlyThatMembersConversation() {
    // auth refuses alice's second update only; handleUpdates(updates, error -> Mono.just(say("failed")))
    // alice "/order?buy" (500), bob "/order?buy" (501), alice reply 500 "book", bob reply 501 "pen"
    // texts contain "failed" and end with "buy:pen"; deletedIds() contains 500 and 501 (bob's at completion);
    // verifyComplete
}
@Test void anExpiredConversationLosesItsPromptsAtTheNextUpdate() {
    // drive the updates with a TestPublisher, since handleUpdates' concatMap fetches updates ahead of their turn:
    // emit alice "/order?buy" and await its prompt (500); clock.advance(Duration.ofMinutes(31));
    // emit bob "/order?buy" (501) and alice reply 500 "book"; complete
    // deletedIds() contains 500 before bob's prompt exists; no "buy:book" text
}
@Test void theEndOfAGroupsStreamDeletesItsOpenPrompts()  // alice "/order?buy" (500), then the Flux completes ->
                                                         // deletedIds() containsExactly 500
@Test void aRefusedPromptDeleteAffectsNoOtherMember() {
    // Review Focus 5: the client throws TelegramApiException for DeleteMessage
    // alice "/order?buy" (500), alice "/order?qty" (replaces -> delete refused), bob "/order?buy&pen"
    // -> "buy:pen" is emitted and the stream completes
}
// CommandsSessionBotTest
@Test void aMemberFailureInAGroupIsAnsweredAndTheChatGoesOn()
    // through the bus: a group update whose dispatch fails gets the error handler's answer executed;
    // the same chat's next update is still handled
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `mvn -B -q clean test -Dtest='TelegramUpdateHandlerGroupTest,CommandsSessionBotTest'`
Expected: compilation fails on the two-argument `handleUpdates`. Once it compiles:
- the delete expectations fail: today's clean-up deletes 100 and 101 and never deletes on replace, expiry or stream
  end;
- the failure test ends the stream with an error.

- [ ] **Step 3: Implement the overload, `promptDeletes`, the five clean-up points, the `DispatcherBotCommand` group
  branch and the `handleChat` wiring**

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `mvn -B -q clean test -Dtest='TelegramUpdateHandler*Test,CommandsSessionBotTest,DispatcherBotCommand*Test'`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/{TelegramUpdateHandler,GroupChats,DispatcherBotCommand,CommandsSessionBot}.java \
  src/test/java/io/github/baevkir/sessionbot/internal/{TelegramUpdateHandlerGroupTest,CommandsSessionBotTest}.java
git commit -m "feat: a group conversation's prompts go however it ends (#90)"
```

---

### Task 7: Documentation and follow-ups

**Files:**
- Modify: `README.md` ("Group chats")
- Modify: `CHANGELOG.md` (0.6.0, Changed)
- Modify: `CLAUDE.md` (core processing flow)
- Modify: `src/main/java/io/github/baevkir/sessionbot/InboundUpdateBus.java` (javadoc)

**Interfaces:** none. The text follows the spec's Compatibility section.

- [ ] **Step 1: Rewrite README "Group chats"**

Cover:
- per-member conversations;
- answers as replies, with the `ForceReply` prompt; privacy mode works;
- what is ignored: chatter, service messages, an unknown or denied `/command` without `@Bot`;
- someone else's prompt and stale taps;
- the clean-up: prompts only;
- the limits: forum topics; anonymous admins share one conversation; menus per chat; the close button is open to
  anyone; one chat's updates are handled one at a time.

- [ ] **Step 2: Add the CHANGELOG entry**

Under 0.6.0 Changed, add **"Group chats work per member (#90)"**, summarizing the README section in 5–7 lines. Say that
private chats are unchanged.

- [ ] **Step 3: Update CLAUDE.md and the `InboundUpdateBus` javadoc**

- **CLAUDE.md, core flow:** the fold state is a conversation per member, and a group's updates are routed first.
- **CLAUDE.md, takeUntil:** the stream ends on a close only in a private chat.
- **`InboundUpdateBus` javadoc:** the handler ends a stream on a close only in a private chat; a group's stream ends
  when the bus times it out.

- [ ] **Step 4: Run the whole build**

Run: `mvn -B -q clean verify`
Expected: BUILD SUCCESS, 0 failures, no javac warning.

- [ ] **Step 5: Commit, then file the follow-ups**

```bash
git add README.md CHANGELOG.md CLAUDE.md src/main/java/io/github/baevkir/sessionbot/InboundUpdateBus.java
git commit -m "docs: group chats per member (#90)"
gh issue create --title "Group chats: per-member command menus" \
  --body "CommandMenuService sets per-chat menus only. In a group, a member's guarded commands could show in their own menu (BotCommandScopeChatMember). Left out of #90: access never depends on the menu."
gh issue create --title "Group chats: prompts in the member's forum topic" \
  --body "In a forum supergroup, a conversation's prompts are not placed in the member's topic (message_thread_id). Left out of #90." 
```
