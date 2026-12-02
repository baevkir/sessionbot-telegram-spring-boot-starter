# The message a command was opened from

Date: 2026-12-02
Status: approved
Issue: #26 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive, no breaking change)

## Problem

A command started from an inline button usually edits the card that button sat on. Since 0.2.0
`CommandContext.getCallbackMessage()` returns the message whose button was tapped: the latest
update's, else the opening update's. That covers family-iot's `TappedMessage.idOf` and
`CallbackMessages.tappedMessageId` (92 calls).

It does not cover a command that asked for a parameter first. The latest tap is then on the prompt,
and the library deletes the prompt as soon as the command has run, so in a command method that
message is always about to disappear. The card has to be found through the opening update instead,
which family-iot does with its own `openingIdOf` / `openingMessageId`. An easy detail to get wrong.

## Goal

`CommandContext` names the message whose button opened the context, so a command edits its card
without a helper of its own, whether or not a prompt came in between.

## Non-goals

- `getCallbackMessage()` keeps its behaviour.
- No method-parameter injection of either message.
- No change to the cleanup after a command. When a renderer turns the card itself into its picker
  and the taps land on it, the card is deleted at close, as today.

## Approaches

- **A. A new accessor beside `getCallbackMessage()`** (chosen). Additive; the two serve different
  readers: a renderer paging its own picker in place wants the prompt, a command method wants the
  card.
- **B. Make `getCallbackMessage()` prefer the opening update.** One accessor, but it changes a
  released method and breaks a renderer that pages its picker through it: the page would land on the
  card and leave the prompt behind.
- **C. Inject the messages as method parameters.** A second way to the same thing, and it depends
  on parameter names.

## Design

```java
/** The message whose inline button opened the context; empty when it was opened by typing. */
default Optional<MaybeInaccessibleMessage> getOpeningCallbackMessage()
```

- A `default` method on `CommandContext`, built on `getCommandUpdate()`, so an application's own
  implementation or mock of the interface keeps compiling. Empty when `getCommandUpdate()` is null.
- For a bare context opened by a stray tap, it is that tapped message.
- `getCallbackMessage()`'s javadoc gains one sentence: after a parameter prompt it is the prompt, which
  the library deletes once the command has run; the card is `getOpeningCallbackMessage()`.
- README (the `CommandContext` section) and CHANGELOG (0.3.0, Added).

The name keeps "callback" because the method returns no message for a typed command: a shorter
`getOpeningMessage()` reads as if it returned the typed `/command` message.

## Tests

- After a tap on a prompt, `getOpeningCallbackMessage()` is the card and `getCallbackMessage()` is the
  prompt.
- A typed command: empty.
- A bare context opened by a tap: the tapped message.
- Through dispatch: a command opened from a card, asked for a parameter and answered on the prompt,
  sees the card in its method, and the card is not among the messages deleted at close.
