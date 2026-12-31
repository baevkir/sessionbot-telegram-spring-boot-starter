# Guards on `@OnCommand` and `@OnCallback` methods (#179) — design

Approved by the owner on 2026-12-29.

## Why

`@Guarded` targets only a type, so a guard covers every command and action on a bean. Now that `@BotCommand` is
deprecated for `@OnCommand`, this splits beans by guard instead of by subject: in family-iot one set of actions
(`McpActions`) is answered by two beans, an unguarded one for a member's own notice and an `@AdminOnly` one for
requests, and `/admin`, `/family` (`@AdminOnly`) and `/ai` (`@AdultOnly`) could not share a bean once they move to
`@OnCommand`.

## Goals

- `@Guarded`, and an app's annotation meta-annotated with it, may go on an `@OnCommand` or `@OnCallback` method.
- Class guards and method guards combine with AND: the class's run first, then the method's. A method guard never lifts
  a class guard.
- Dispatch, `/help`, the per-chat menus (`CommandMenuService`) and the default menu treat a method's guards as they treat
  its class's.
- A guard on a method that is neither `@OnCommand` nor `@OnCallback` fails startup, naming the method, online and
  offline.
- Apps can pin a method's guards in tests, as they pin a class's.

## Non-goals

- Different guards for the branches (methods) of one `@OnCommand` command.
- Guards on a `@BotCommand`'s `@CommandMethod`: the class is deprecated and keeps class guards only.
- Any change to how a denial is answered (`GuardDeniedHandler`, also for a tap on a guarded `@OnCallback`).

## Anti-goals

- A command branch whose guard is not visible on it: a reader of any method of a guarded command sees the guard there.
- A stray `@Guarded` that silently guards nothing.

## Approaches

For the branches of one command:

- **A (chosen): one guard set per command, repeated on every method.** Methods that disagree fail startup, as they do
  on `hidden` and `ephemeral`. The check stays where it is (before `process`), so the menu and `/help` stay simple.
  Costs repeating `@AdminOnly` on each branch.
- B: one set per command, declared on any one method, as the description is. Less to write, but an unannotated branch
  reads as open, which is wrong for an access annotation.
- C: guards per branch. The check would move inside the dispatcher, after the branch is matched, so a member could
  answer several prompts before a refusal, and the menu, which shows a command once, could not express it.

For how: method guards flow into the existing `RegisteredCommand.guards()`, which dispatch, `/help` and the menus
already read through `CommandGuards.permits`. A separate per-method evaluation layer would contradict A.

## Decided

- `@Guarded` gains `ElementType.METHOD`; its javadoc says so. An app's meta-annotation adds `METHOD` to its own
  `@Target`.
- `GuardResolver.guardTypes(Class<?> beanType, Method method)` (public, beside `guardTypes(Class)`): the guards that
  apply to the method on that bean — the bean class's first, then the method's own (direct, inherited from an
  overridden method, meta-present), de-duplicated. It takes the bean's class, not the method's declaring class, so a
  method a guarded bean inherits from an unguarded parent keeps the bean's guard.
- `MethodCommand` takes its guards from its first method, `ActionCommand` from its method, a `@BotCommand` from its
  class as today. Guard beans are resolved at startup as today; a missing or ambiguous bean fails startup, naming the
  command.
- `OnCommandChecks` fails startup when the methods of one command carry different method guards, compared as sets
  (my call: order of evaluation is the first method's). The message names the method, as the `hidden` check does.
- `HandlerMethods` checks every bean's methods: a method carrying `@Guarded` (direct or meta-present) that is neither
  `@OnCommand` nor `@OnCallback` fails startup, naming the method. This covers `@CommandMethod`, `@CommandFallback`
  and plain methods, on any bean (my call: every bean, as Spring scans for `@EventListener`, so a stray guard never
  passes unseen). `HandlerMethods` runs online and in the offline `CommandChecks`, so both cover it.
- Docs: README (the "Command guards" section, the `@OnCommand` and `@OnCallback` examples, and the migration note that
  says to keep `@Guarded` on the class), CHANGELOG "Added", CLAUDE.md "Command guards".

## Left to the builder

- The exact wording of the startup failures, following the existing `OnCommandChecks` messages.
- Where the misplaced-guard check lives (a method of `OnCommandChecks` or a small sibling), as long as `HandlerMethods`
  runs it for every bean.
