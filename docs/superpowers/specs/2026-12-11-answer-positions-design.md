# Answers addressed by position

Date: 2026-12-11 · Status: approved by the owner · Milestone 0.10.0 · Issue #139

## Intent

Today every answer is appended to the conversation's answers and takes the template's next position. So answers come
only in order, an answer once given cannot be changed, and a tap on an older prompt's button lands in whatever
position is asked now. This step lets an answer say which position it is for. A person can then change an answer
they already gave, by tapping a button on its prompt again or replying to that prompt, and the conversation keeps the
others. A bot can offer a "change the date" button anywhere.

This is the second of the five steps toward forms (#142): (1) parameter records (#138, done), (2) answers addressed
by position, (3) renderers that return a `Screen` (#140), (4) quick answers in the date and time renderers (#141),
(5) forms, whose fields are filled in any order and changed after they are filled. Forms need this step. It is
useful on its own, so a plain one-by-one conversation gets answer changes without any change to the bot.

## What a person sees

```
/order          → bot: "Product?"  [book] [pen]          (@OnCommand order(product, count): position 0)
tap [book]      → bot: "Count?"                          (position 1)
tap [pen] on "Product?" again → bot: "Count?"           (product is now "pen"; count is asked again)
types "3"       → the command runs with pen × 3
```

A reply (in a group, the only way to answer) to an older prompt changes that prompt's answer in the same way.

## What a bot writes

Nothing new for prompts: a prompt knows its position. To address a position from a button that is not on a prompt:

```java
CommandBuilder.create().at(2).addAnswer("2026-12-24").build()   // "2026-12-24#at:2": answer position 2
CommandBuilder.create().at(2).build()                            // "#at:2": ask position 2 again
```

## Behaviour

**Answers are kept by position.** The conversation holds its answers as a list in which a position not answered yet
is `null`. Trailing `null`s are trimmed, so the list ends at the last answered position. `CommandContext.getAnswers()`
returns that list, `null`s included. Before this change it held no `null`, and with in-order answers it still holds
none.

**Where an update's answers go.** The first rule that applies gives the position of the update's first answer. Any
further answers take the positions after it.

1. the update's `at` dynamic parameter;
2. the prompt the update answers: the message its tap is on, or the message it replies to, when that message is one
   of the conversation's prompts;
3. the conversation's latest prompt: the one sent last as a new message (an edit in place, such as calendar
   navigation, does not make a prompt the latest);
4. the first position without an answer, which is the end of the answers when there are no gaps, as today. This
   covers an update after a prompt without a position (the "no method matches" prompt).

A tap on a message that is not one of this conversation's prompts (a card, or a prompt of a conversation a new
command replaced) has no prompt of its own, so it falls to rule 3, as today.

A write replaces what the position held. An opening command's answers start at 0, or at its `at`.

**Each prompt remembers its parameter.** When a step asks for a parameter, every message the step sends is recorded
as a prompt for that parameter: its name and its position, the placeholder's index (`ParameterRequest.getIndex()`,
which renderers already get). The prompt from `reask` gets the rejected parameter. The "no method matches" options
prompt has neither. A write through a prompt goes to its parameter's position in the method matched now, which after
a fork change may differ from the position it was asked at; if that method has no parameter of the name, the prompt
is stale (see Out of range).
A prompt is matched to a tap or a reply by its `MessageRef`, as group routing already does (`GroupChats.tappedPrompt`,
`repliedToRef`).

**A tap without answers on a prompt asks that prompt's position again.** So does an `#at:i` without answers. This
covers the date and time renderers' month and hour navigation, which edits the tapped prompt, on an older prompt as
well. The step asks position `i` even when it is answered, and leaves its answer as it is until a new one comes. If
`i` is not an answer parameter of the matched method, the request is ignored and the step goes on as usual. `skip:i`
and `refreshContext` keep their meaning and come first: a skip writes the empty answer at `i`, and a refresh
rebuilds the conversation.

**What is asked.** With no position requested, the step asks the missing parameter whose placeholder comes first in
the template, as today. Gaps make this the first gap, not the end. Every step that does not finish the command asks
as today, with a new prompt: after a change through an older prompt the current question is sent again, so the
person sees the change was taken and, in a group, gets the reply field again. The earlier copy stays until the
conversation ends and is deleted with the other prompts.

**A rejected answer is asked again alone.** An answer outside its options, or one that does not convert, clears only
its own position. The answers after it stay. Today they are dropped.

**Changing a fork.** A write that changes the value at a position the matched method has as a literal starts a new
branch. The new method is the one today's matcher picks for the branch's literals alone: the answers up to and
including the fork, plus each later answer the old method had as a literal, every later placeholder answer left out.
That is the method the person would have reached by starting with those literals; of two that fit, the one with
fewer placeholders wins, as today. Each placeholder answer after the fork is then carried by its parameter's name to
the new method's placeholder of the same name, if there is one. All other answers after the fork are dropped.
Whatever the new method then misses is asked. If no method matches, everything after the fork is dropped and the
existing "no method matches" prompt follows.

**Out of range.** An `at` beyond the longest template of the command, or a write or an ask through a prompt whose
parameter the matched method no longer has (after a fork change), is ignored: the answers stay as they were and the
step goes on as for an update without answers. This is logged at DEBUG.

## Wire format

One new dynamic parameter: `at:<position>`, where `<position>` is a zero-based index in the template, the same index
`skip:<index>` and `ParameterRequest.getIndex()` use. Prompts never carry it, so their callback data does not grow.
An explicit button pays 5 to 6 bytes of the 64. Typed text never carries dynamic parameters, so typed text is
addressed only by its reply, or else to the latest prompt.

API: `CommandBuilder.at(int position)`, `DynamicParameters.getAnswerPosition()` (an `OptionalInt`), and the constant
`CommandConstants.ANSWER_POSITION_DYNAMIC_PARAM = "at"`.

## Goals, non-goals, anti-goals

- Goals: answer a position out of order; change an answer already given, through its prompt or an `at` button; keep
  the other answers; no change needed in a bot or renderer; callback data of prompts unchanged.
- Non-goals: several prompts open at once and a form card (#142); `Screen` renderers (#140); offering a fork's
  branches (#143); deleting or editing an older prompt when its answer changes; addressing by parameter name on the
  wire.
- Anti-goals: an old button silently writing an answer into a parameter it was not made for; a conversation that can
  no longer finish because of a stale position.

## Compatibility

A bot that answers in order sees no change: positions then always equal the end of the answers. These things change:

- A tap on an older prompt changes that prompt's answer. Today it is taken as the answer to the current question,
  which was a bug.
- A rejected answer no longer drops the answers after it.
- `getAnswers()` may contain `null`.
- A template whose placeholder without `@Parameter` comes before an asked one no longer shifts the answer into the
  wrong slot.

Each change goes into the 0.10.0 CHANGELOG.

## Approaches

- **A. Explicit position in callback data only** (`#at:i` on every button). Every renderer, the bot's own included,
  must add it, and every prompt button grows by 5 to 6 bytes. Rejected.
- **B. Position from the prompt, explicit only where there is no prompt** (chosen by the owner). Renderers are
  unchanged, prompts do not grow, and old buttons keep working.

## Owner's decisions

- Approach B.
- After a change through an older prompt the current question is sent again, rather than the bot staying silent.
- A rejected answer is asked again alone, keeping the answers after it.
- Changing a fork's literal chooses the method again and asks again what does not fit the new branch.

## My calls (the owner may overrule)

- "Fits the new branch" means a placeholder of the same parameter name in the new method; the new method is what
  the matcher picks for the branch's literals.
- A prompt remembers its parameter's name as well as its position, so an old prompt follows its parameter or goes
  stale, never writing into another parameter.
- The latest prompt is the one sent last; an edit in place does not count.
- Rule 4 is the first gap, not the end (the same with no gaps), so a gap at a literal can still be filled.
- A tap on a message that is no prompt of this conversation falls to rule 3, as today.
- A tap without answers on a prompt asks that prompt's position.
- An `at` on an opening command shifts where its answers start.
- Gaps are `null` in `getAnswers()`, not a marker string.
- An out-of-range position is ignored at DEBUG, not answered with the stale toast.

## Left to the builder

- Where the fork check lives. It needs the method matcher, so it is likely the dispatcher, before `rejectedAnswer`,
  as `ActionCommand.fillAnswers` runs before dispatch.
- How `ConversationState` stores the pending update's position next to the committed answers, and how
  `commitPendingAnswers`, `fillAnswers` and `dropAnswersFrom` adapt.
- How the step's asked position reaches the place where a sent prompt is recorded
  (`TelegramUpdateHandler.dispatchCommand` → `addQuestionMessage`).
