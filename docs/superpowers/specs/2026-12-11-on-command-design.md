# @OnCommand: a command as a method on any bean (#69)

Date: 2026-12-11 · Status: approved by the owner · Milestone 0.9.0

## Intent

A button handler is a method on any bean (`@OnCallback`, #47); a command is still a class: `@BotCommand` on a
`@Component` with `@CommandMethod` templates. `@OnCommand` lets a command be a method too, its `@Parameter`s asked
in declaration order, with no template to keep in step with the signature. `@BotCommand` stays as it is, not
deprecated.

The family-iot bots (all on 0.7.0) show what a command method has to cover. Of their ~25 menu commands, 16 are one
method, with no answers (`rooms`, `tasks`, `today`) or with answers asked for (`train {planCode}`, `meal {words}`).
`start` (in every bot) and `last` are two methods: bare, and with one argument (`/start CODE` from a deep link,
`/last PLAN`). `admin`, `ai` and `family` add a catch-all `{first}&{second}&…` for buttons sent before they became
actions. Literal routing (`health`'s 15 methods, `money`'s `child&{login}`) is buttons on the command's card,
which `@CallbackAction` now covers; `@OnCommand` does not route on literals. The ~75 hidden `@BotCommand`s are
button handlers, `@OnCallback`'s job.

## What a bot writes

```java
@Component
@Guarded(FamilyOnly.class)                       // on the class, as for @BotCommand and @OnCallback
public class TrainingCommands {

    @OnCommand(value = "today", description = "{command.today:Today's training}")
    public Mono<Screen> today(User from) { ... }

    @OnCommand(value = "train", description = "Start a training")  // /train asks for the plan; /train push runs at once
    public Mono<Response> train(@Parameter("planCode") String planCode, User from) { ... }

    @OnCommand(value = "start", description = "Join the bot")
    public Mono<Response> start(User from) { ... }

    @OnCommand("start")                            // /start CODE, from a deep link; the description is on the other
    public Mono<Response> start(@Parameter("code") String code, User from) { ... }
}
```

`@OnCommand` (package `annotation`, on methods): `value` (the name), `description` (default `""`, a
`{key:default}` label as on `@BotCommand`), `hidden` and `ephemeral` (default `false`, as on `@BotCommand`).

## Behaviour

**Found** once the singletons exist, in the same pass over the beans that finds `@OnCallback` methods, and invoked
through the bean, so its proxies apply (as `ActionHandlers` does today). A method may sit on any bean, a
`@BotCommand` class included.

**One command per name.** The `@OnCommand` methods of one bean that share a name are one command. Each method's
template is its `@Parameter`s' placeholders in declaration order (`train` → `{planCode}`, the bare `start` → the
empty template), and `MethodMatcher` picks among them as it picks among `@CommandMethod`s today:

- no answers: the method without `@Parameter`s, if there is one; else the one with the fewest, which asks for them;
- n answers: of the methods with at least n `@Parameter`s, the one with the fewest.

So a bot asks only for the parameters of the method it picked; a method with more `@Parameter`s than another is
reached only when the answers already outnumber the smaller one's (`/x?a&b`, a button). The README says so.

The method is picked again on each update, from the answers there are, as for a `@BotCommand`. A rejected answer
is re-asked with those after it dropped (`DispatcherBotCommand.reask`), so with `x(a)` and `x(a, b)` a button
`/x?BAD&v` ends in `x(a)` once `a` is answered again, and `v` is lost. Accepted (my call): it needs two overloads
of which one extends the other, reached by a button, which an action does better; keeping the picked method for the
whole conversation would need `ConversationState` to remember it.

**Extra answers are dropped.** When there are more answers than the most `@Parameter`s any of the command's
methods takes, all of them are dropped before a method is picked, and the command starts afresh: `/rooms kitchen`
opens the rooms, and a button sent when the name was a `@BotCommand` (`/admin?module&5&mcp&on`) opens the command
afresh, so the `stale` catch-alls are not needed. A typed command carries at most one answer
(`MessageDescriptor.parseTyped`), a button any number, so only a button made for an older command has too many;
keeping its first answers would run the command with a value meant for the old one (the owner's call after the
final review).

**As any command.** It is another `RegisteredCommand` (a `DispatcherBotCommand` over a `CommandsDispatcher` built
for the methods, as `ActionCommand` is for an action): shown in `/help`, the default menu and `CommandMenuService`'s
menus unless `hidden`; `AuthInterceptor`, `permitCommands`, class-level guards, renderers, options and their
startup checks, re-asking a rejected answer, return values, injected parameters, group routing and `ephemeral`
work exactly as for a `@BotCommand`.

**Menu order.** `/help` and the menus list `/help`, then the `@BotCommand`s as today, then the `@OnCommand`
commands: beans in the order the context registered them, and within a bean by the declaration order of each
command's first method. Reflection does not keep declaration order, so it is read from the class file through
Spring's `MetadataReader` (as `ConfigurationClassParser` orders `@Bean` methods); a class whose file cannot be read
falls back to the order of the method names, so the menu never changes between runs.

**The default menu is sent after the methods are registered.** Today `CommandsSessionBot`'s `@PostConstruct` sends
`SetMyCommands`, before any `SmartInitializingSingleton` runs, so it would miss every `@OnCommand`. It moves to a
`SmartLifecycle.start()`, which runs after all of them, and does not depend on `BotRegistration` (an app's own
`TelegramBotsLongPollingApplication` replaces that). `CommandMenuService` reads the commands when called, so an app
calling it from its own `@PostConstruct` gets a menu without the `@OnCommand`s; its javadoc says to call it once the
context has started.

## Startup checks

Each fails startup with an `IllegalStateException` naming the method (`TrainingCommands.train (@OnCommand /train)`),
online and offline (`CommandChecks` runs the same pass with `resolveBeans` false):

1. A name that is empty or holds whitespace or one of `/@?&#:%` (the wire format's reserved characters, as for an
   action key); a visible one (not `hidden`) that Telegram's menu refuses: 1 to 32 lowercase Latin letters, digits
   or underscores.
2. A name that clashes with `/help`, a `@BotCommand`, or an `@OnCommand` of another bean. An action key that equals
   an `@OnCommand` name keeps today's message ("the key 'x' is taken by the command /x"): commands register first.
3. Two methods of one command with the same number of `@Parameter`s (`MethodMatcher` could not tell them apart).
4. Methods of one command that disagree on `hidden` or `ephemeral`, or give two different non-empty `description`s
   (a description may sit on one method, or repeat the same on several).
5. A visible command (not `hidden`) with no `description` on any of its methods: telegrambots refuses a menu entry
   without one, and that fails the whole `SetMyCommands`, not just the entry. The message says to give a
   `description` or `hidden = true`. Only the raw string is checked; a `{key:default}` label resolves per locale
   later. (`@BotCommand` has the same trap; #130 deals with it apart, since a check there changes existing bots.)
6. A method that is also a `@CommandMethod`, a `@CommandFallback` or an `@OnCallback`, or takes a `@CallbackAction`
   record, or two `@Parameter`s of one name.
7. What `ParameterOptions` and `TemplateChecks` already check for a command's methods.

## Goals, non-goals, anti-goals

- Goals: a command as concise as an action; one method for most commands; `start` with and without a deep-link
  code; startup failures for every misdeclaration above.
- Non-goals: routing on literal answers (buttons do that); per-method guards (guards are per class, as for actions);
  a `@CommandFallback` for `@OnCommand`; deprecating `@BotCommand`; migrating family-iot (its own session).
- Anti-goals: an existing bot behaving differently in any way but the moment its default menu is sent; a menu
  order that changes between runs or JVMs.

## Compatibility

Additive. `@BotCommand`, `@CommandMethod` and the buttons already in chats work as before. The default menu is sent
at context start rather than when `CommandsSessionBot` is built, a moment later in the same startup. CHANGELOG
0.9.0 "Added"; README gains a "Commands as methods" section next to `@BotCommand`'s; CLAUDE.md's dispatch section
names the new pieces.

## Approaches

- **Several methods per name, told apart by their number of `@Parameter`s (chosen by the owner).** Java
  overloading; reuses `MethodMatcher`'s scoring and template checks; covers `start`/`last`.
- One method per name, an absent `required = false` parameter left `null` instead of asked: shorter, but
  `required = false` already means "asked, with a skip button", and would mean something else here.
- Strictly one method per name: simplest, but every bot's `start` stays a `@BotCommand`.

## Left to the builder

The names of the internal classes (e.g. `ActionHandlers` becoming a scanner of both annotations, a `MethodCommand`
next to `ActionCommand`, `MethodMatcher.forCommand`, `CommandsDispatcher.forCommand`,
`CommandsFactory.registerCommands`); which `SmartLifecycle` sends the default menu; the exact wording of the
startup messages, following `ActionHandlers`' and `TemplateChecks`'.
