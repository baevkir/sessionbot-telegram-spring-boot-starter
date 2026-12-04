# Screens: text components, typed actions and responses

Date: 2026-12-04
Status: approved (approach B and `ScreenSender.onCard` chosen by the owner; the rest are the
implementer's calls, reviewed by the owner)
Issues: #56 (text), #47 (actions), #54 (responses) — milestone 0.4.0
Target: 0.4.0-SNAPSHOT (additive; every existing bot upgrades without code changes)

## Problem

Building what a bot shows takes kilometres of strings and list-in-list. In family-iot:

- text: 20 `new StringBuilder`, 125 `.append(`, 36 `String.format`, 37 `"<b>"` literals, escaping
  remembered at every interpolation;
- keyboards: 147 `new InlineKeyboardRow`, 63 `InlineKeyboardButton.builder()`, nine copies of a
  `button(text, callback)` helper;
- sending: 217 `.chatId(`, 108 `.parseMode(ParseMode.HTML)`, twelve `card(...)` methods that edit the
  card or send a new one with a `messageId` threaded through by hand, and pairs like
  `ListsPresenter.screen()` / `rewrite()` that differ only in send versus edit;
- buttons: 86 of 109 `@BotCommand`s are hidden button handlers, routed by templates such as
  `"{listId}"`, and every button is built with `CommandBuilder` in a class far from its handler
  (shopping-bot's `Callbacks`: 35 keys, 189 lines). Nothing checks that a button and its handler agree.

The owner wants building a reply to feel like building a UI: a screen described once from its data,
buttons that say what they do, and the library deciding how it reaches the chat.

## Goals

- A screen is a pure function of data: text composed from components, plus a keyboard, with escaping
  by construction. The same screen is sent or edited in place.
- A button carries a typed action (a record); the compiler checks the button against its handler.
- A handler returns what should happen (show this on the card, toast, delete), not Telegram methods.
- Screens are testable without Telegram: plain values with `equals`.
- Buttons already in chats keep working, including after a hidden command is rewritten as an action.

## Non-goals

- Server-side screen state, and handlers as lambdas. A screen's state lives in its actions (ids, page,
  mode) or in the app's own storage. A store for state too big for an action is the later option C.
- Built-in widgets (paging, calendar, multi-select). They become plain `Keyboard` components later.
- Parameter renderers returning screens; prompts stay as they are.
- Reply (non-inline) keyboards, web-app, login, switch-inline and pay buttons (a raw button covers
  them).
- Locale-aware number and date formatting; a value renders with `String.valueOf`.
- Guards on a single handler method; guards stay per class, as for commands.
- Deprecating `CommandBuilder`, raw `PartialBotApiMethod` results, or `@CommandMethod` templates.

## Anti-goals

- An old button that silently runs the wrong handler, or runs with a wrong value.
- A change that makes an existing bot fail to compile or behave differently.

## Approaches

- **A. Server-side components, as in Vaadin or Wicket.** A button gets a listener lambda and the screen
  lives in memory. The most pleasant to write, but every button dies at a restart or deploy. Persisting
  the lambdas is unsafe: a lambda is a synthetic method (`lambda$render$0`) whose name shifts when the
  class changes, so a stored button may call another handler after a deploy.
- **B. Typed actions and screens as pure functions, as in Elm or React** (chosen). A tap carries an
  action record. Its handler reloads the data and returns a new screen, which the library edits in
  place. Nothing is kept on the server, so buttons survive restarts and several instances; the cost is
  Telegram's 64 bytes of callback data, enough for ids and small flags.
- **C. B plus a server-side store for screen state** (later, with #50). A button carries a short id of
  state kept in a `ScreenStore`, for state that does not fit 64 bytes. It builds on B without changing
  its API: handlers keep stable names (an action type, never a lambda).

Within B, two calls were weighed:

- **Action wire format.** A new format with its own prefix (#47's first idea) versus an action being a
  hidden command: key as the command name, components as answers, `/sb?42`. The second is chosen: it
  reuses the parsing, fold, auth, guards and parameter asking that exist, and a hidden command rewritten
  as an action with the same key and component order keeps every button already in the chats working.
  The cost: action keys share the command namespace, and `/` and `?` take two of the 64 bytes.
- **Responses bound to the context or not.** #54 sketched `Reply.in(context)...`. Chosen: context-free
  values (`Response.onCard(screen)`) that the library binds to the chat and card when it executes them,
  so a screen and a response can be built and compared in a test with no context. The name `Reply` is
  already taken by `handler.Reply`.

## Design

Four parts, each with its own plan and pull request, in this order: 1 and 2 are independent, 3 needs
both, 4 needs 3. Each part is usable on its own. Part 1 starts after 0.3.0 is released, so all of it
lands in the 0.4.0 section of the CHANGELOG.

### Part 1. Text (#56): `io.github.baevkir.sessionbot.text.Text`

`Text` is an immutable node; its static factories are the whole API
(`import static io.github.baevkir.sessionbot.text.Text.*`).

```java
Text familyCard(FamilyView family, String note) {
    return lines(
        line(bold(family.name()), " · members: ", family.memberCount()),
        when(family.deletedAt() != null, () -> line("🗑 deleted ", family.deletedAt())),
        each(family.members(), member -> line("• ", link(member.name(), member.url()))),
        note);                                             // null: skipped, no blank line
}
```

- Parts are `Object...`: a `String` is always text and is escaped; a `Text` is kept as is; any other
  value renders as `String.valueOf` and is escaped; `null` is skipped.
- Structure: `of(...)` and `line(...)` concatenate; `lines(...)` joins its parts with a line break and
  `paragraphs(...)` with a blank line, and in both a `null` or empty part leaves no empty line;
  `when(condition, supplier)`; `each(items, mapper)` (its parts joined as `lines`).
- Formatting: `bold`, `italic`, `underline`, `strikethrough`, `spoiler`, `code`, `pre(text)`,
  `pre(text, language)`, `blockquote`, `link(label, url)`, `mention(label, userId)`. Each takes parts as
  above, so they nest.
- `t(key, args...)`: a label resolved through the app's `MessageSource` in the viewer's locale. The
  label's pattern is trusted HTML (the app's own bundle, as the library's prompts already are); its
  arguments are escaped.
- `trusted(html)`: HTML the app vouches for, kept unescaped. It exists for migrating existing
  presenters; its javadoc says so.
- `String html()` renders Telegram HTML; it fails with `IllegalStateException` naming the key when the
  text holds a `t(...)`. `BotLabels.html(Text, User)` (new) renders with labels resolved in that user's
  locale (`null`: the bot-wide locale).
- `int length()`: the visible length, as Telegram counts it (without tags), for the limit checks in
  Part 3.

### Part 2. Actions (#47)

```java
@CallbackAction("sb")                              // the key: a hidden command name
public record OpenBoard(long listId) {}

@Component
public class BoardActions {                        // any bean; @Guarded on the class applies
    @OnCallback
    public Mono<Screen> open(OpenBoard action, User from) { ... }

    @OnCallback                                    // a @Parameter besides the action is asked for
    public Mono<Response> rename(RenameList action, @Parameter("name") String name) { ... }
}
```

- **Wire format.** An action encodes as a hidden command: the key, then its components as answers in
  declaration order, escaped by `WireFormat`: `OpenBoard(42)` is `/sb?42`. `CommandBuilder.action(Object
  action)` (new, static) returns a builder seeded with it, for raw keyboards.
- **Components.** Supported types: `String`, `boolean`, `int`, `long`, `BigDecimal`, `UUID`,
  `LocalDate`, their boxes, and enums. The library encodes and decodes them itself, with fixed rules:
  ISO for dates, `name()` for enums, `toPlainString()` for decimals; not through Jackson, so the encoder
  needs no bean and an app's mapper settings never change what a button means. A `null` component is
  the existing null marker (`null`, which old buttons already carry); a `String` component equal to
  the marker, and an empty `String` component (which `split("&")` would drop at the end), round-trip
  too. Implementer's call: how.
- **Startup checks** (fail like guards, naming the record and the method): an action key that is
  empty, holds whitespace or any of `/ @ ? & # : %`, equals `help` or another command's or action's
  key; a component of an unsupported type; two `@OnCallback` methods for one record; an `@OnCallback`
  method without exactly one `@CallbackAction` parameter.
- **Handlers.** `@OnCallback` methods on any Spring bean, found the way `@EventListener` methods are
  (after the singletons exist) and registered before the bot starts polling, so the bot's registration
  moves to a later startup phase. They are invoked through the bean (so proxies such as `@Transactional`
  apply). Without a token there is no command registry, so no action is registered or checked, as for
  commands. Besides the
  action, a handler may take what a `@CommandMethod` can (`CommandContext`, `User from`, `String
  chatId`, `UpdateWrapper`, `DynamicParameters`) and `@Parameter` parameters, which are asked for after
  the action's components, as a command's are. It returns what a `@CommandMethod` may, plus `Screen` and
  `Response` (Part 3).
- **Dispatch.** Each action becomes one hidden `RegisteredCommand` registered in `CommandsFactory`, so a
  tap folds, authorizes (`permitCommands` takes action keys too), runs guards and asks parameters
  exactly as a command tap does today. Like a command button, a tap starts its own conversation and
  leaves an open one behind. It is absent from `/help` and the menus.
- **Stale buttons.** Components are positional. A component appended to a record decodes as `null` on
  buttons built before (missing components are filled before any `@Parameter` is asked, so a typed
  reply is never read as one); a missing primitive component, or a component that no longer decodes (an
  enum constant renamed), makes the tap stale: it is answered with a toast (label `action.stale`, "This
  button is out of date") and no handler runs. Answers beyond the components go to the handler's
  `@Parameter`s in order; with none, they make the tap stale. So dropping or reordering components needs
  a new key, which the README says. A renamed key is an unknown command, as today.
- **64 bytes.** Encoding an action longer than 64 bytes fails with `IllegalArgumentException` naming the
  record, when the button is built (`CommandBuilder.action` keeps today's warning on `build()`).
- **Trust.** Callback data can be forged and a user can type `/sb 42`, as with any hidden command today:
  a handler checks that the caller may act on the ids an action carries. The README says so.

### Part 3. Screens and responses (#54, text messages)

Package `io.github.baevkir.sessionbot.screen`.

```java
public Screen render(List<ShoppingListView> lists, Map<Long, Integer> pending) {
    return Screen.of(lists.isEmpty() ? t("lists.empty") : line("🛒 ", bold("Shopping lists")))
        .grid(1, lists, list -> Button.of(list.name() + " · " + pending.getOrDefault(list.id(), 0),
                                          new OpenBoard(list.id())))
        .row(Button.of("{button.newList:➕ New list}", new NewList()));
}
```

- **`Screen`**: an immutable value of text plus a keyboard. `Screen.of(Text)`, then `row(Button...)`,
  `grid(perRow, buttons)`, `grid(perRow, items, mapper)`, `keyboard(Keyboard)`. `Keyboard` has the same
  row methods without text, so a reusable fragment (a pager, a back row) is a method returning a
  `Keyboard`. For tests: `text()`, `buttons()` (in order), `button(label)` (an `Optional`).
- **`Button`**: `Button.of(label, action)`, `Button.data(label, callbackData)` (for existing commands
  and `CommandBuilder`), `Button.url(label, url)`, `Button.close()` (the `EphemeralMessages` close
  button), `Button.raw(InlineKeyboardButton)`. A label goes through `BotLabels.resolve`, so
  `{code:fallback}` works as in renderers. `Button.action()` returns the record, for tests.
- **`Response`**: an immutable list of steps the library carries out in order:
  - `Response.onCard(screen)`: edit the card the conversation was opened from
    (`getOpeningCallbackMessage()`), else send a new message;
  - `Response.send(screen)`; `Response.edit(messageId, screen)` (else send);
  - `Response.deleteCard()`; `Response.delete(messageIds)`;
  - `.toast(text)`, `.alert(text)`: the answer to the tap, sent first, through the tap's claim
    (`CallbackAnswers.Pending`), so it never races the automatic answer. It is only ever the answer to
    a tap: when the update that completes the handler is not one (a typed answer to a `@Parameter`, a
    typed command), it is dropped with a DEBUG log;
  - `.then(Response)` appends another response's steps.
- **Results.** A `@CommandMethod` or `@OnCallback` method may return `Screen` (meaning
  `Response.onCard(screen)`), `Response`, a `Mono` or `Flux` of either, or anything it may return
  today, mixed in one `Flux`.
- **Execution.** Steps run in order with the command's other results, in the chat and with the viewer's
  locale taken from the context. Fallbacks: an edit Telegram calls unchanged succeeds; an edit of a card
  that is gone or inaccessible sends a new message; a delete Telegram refuses (older than 48 hours)
  removes the keyboard instead, as `EphemeralTimers` does. Telegram's answers are read through
  `executeOrThrow`, and these rules rely on what the pre-0.3.0 real-bot checks confirm. A step that still
  fails is logged and the later steps and the close cleanup still run, as a raw result's failure is
  today; with an executor that does not override `executeOrThrow`, no fallback can fire and failures are
  only logged.
- **Rendering checks.** When a screen is rendered: visible text over 4096 characters fails with
  `IllegalArgumentException`; an action no `@OnCallback` handles fails, naming the record.
- **`ScreenSender`**, a bean built on `MessageSender` (so it also works offline), for when the caller
  needs the message a screen ended up in, or is outside a command:
  - `Mono<Message> onCard(CommandContext context, Screen screen)`: what `Response.onCard` does, with
    the same fallbacks, emitting the card or the message sent in its place. A handler that keeps the
    card's id chains on it (owner's choice over a hook inside `Response`, which keeps `Response` a
    plain value):
    ```java
    return screens.onCard(context, boardScreen.render(view))
        .flatMap(card -> boards.remember(chatId, card.getMessageId(), caller, listId, BoardMode.buy));
    ```
  - `Mono<Message> send(String chatId, Screen screen, User viewer)` and `Mono<Message> show(String
    chatId, int messageId, Screen screen, User viewer)` (edit, else send), for app code outside
    commands. `viewer` picks the locale; `null` is the bot-wide one.
  - A failure fails the `Mono` (a `TelegramCallException` as `MessageSender` classifies it), once the
    fallbacks have been tried.

### Part 4. Every message type (#54, media)

A direction, not the design: Part 4 gets its own short design before its plan, once Part 3 has run in
family-iot. The open point is how an edit picks its method when the library does not know what the card
shows (no state is kept; the tapped message is the only source, and only while it is accessible).

- `Screen.photo / document / video / animation / audio / voice(Media, Text caption)`,
  `Screen.videoNote / sticker(Media)`, `Screen.location`, `venue`, `contact`, `dice`, `poll`, and
  `Screen.album(List<Media>, Text caption)` (no keyboard: Telegram does not allow one on an album).
  `Media.id(fileId)`, `Media.url(url)`, `Media.bytes(name, bytes)`. A caption over 1024 visible
  characters fails.
- Edits pick the method the card needs: text → `editMessageText`; caption only →
  `editMessageCaption`; new media within the types Telegram allows → `editMessageMedia`; keyboard only →
  `editMessageReplyMarkup`; live location → `editMessageLiveLocation`.
- What Telegram cannot edit (text into a photo, a sticker, a poll, a media change across types) is
  replaced: the card is deleted and the new message sent, so `onCard` always ends with the card showing
  the screen.

## What success looks like

- The shopping-bot lists screen and its board button, rewritten on Screens, lose `ListsPresenter`'s
  send/edit pair, the `Callbacks` entries, the hidden command's template and the hand-threaded
  `messageId`; the board's remembered card id stays right when the card is sent anew. Buttons already
  in the chats keep working. (The family-iot migration is its own issue.)
- The example bot (#29) is written with Screens.

## Left to the implementer

Internal class names and how a `Response` executes inside the dispatch, the encoding of a `null`
component, the exact `Text` line-joining rules beyond those above, and the README's structure.
