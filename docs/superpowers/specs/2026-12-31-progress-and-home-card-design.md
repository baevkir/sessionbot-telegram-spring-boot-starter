# A placeholder while a command works, and a home card (#173)

## Why

family-iot writes both by hand: three commands send «⏳ …» and edit it into the result, and a child who does not
remember command names has only `/start` and the menu.

## 1. `Response.progress`

- `Response.progress(Screen placeholder, Mono<Response> result)` sends the placeholder as `Response.send` does;
  `Response.progressOnCard(…)` shows it as `Response.onCard` does (on the tapped card, else a new message).
- Telegram's `typing` is sent at once and every 4 s until the result comes; a private conversation shows none, as
  today.
- A result within `sessionbot.telegram.progress-delay` (default 1s; 0 sends the placeholder at once) skips the
  placeholder: it runs as it would have without `progress`.
- Otherwise the placeholder is shown, and when the result comes its first step that shows a screen is shown on the
  placeholder instead (as `Response.edit(MessageRef, Screen)`); its other steps run as usual. A result with no such
  step, or whose first one is an album, deletes the placeholder (an album is then sent as it says).
- A failing result deletes the placeholder and is the command's error (a `Refusal` shown as #171 shows it).
- A placeholder Telegram refuses leaves the result to run as it would have without `progress`.
- In a `ScreenParameterRenderer`'s response it is dropped with a WARN, as `Response.start` is.

## 2. The home card

- Opt-in: `@OnCommand(button = "📋 Board")` (a `{key}` label is resolved per viewer). A command without one is not
  on the card; a bot without any has no card.
- The card is the label `home.title` («What shall we do?») over the buttons, two per row, in menu order, of the
  commands the menu lists for the viewer: not hidden, every guard permitting. A tap starts the command as typed.
- `Response.home()` sends it (as `Response.send`); with no button for the viewer it sends nothing.
- A bot whose app declares no `start` command answers `/start` with the card, else with `/help` as today.
- `/help` is unchanged.
- Startup fails on methods of one command that give two buttons, and on a hidden command with a button.

## Approaches

- Placeholder: always sent (rejected: a fast result flickers) vs. after a delay (chosen).
- Placeholder place: only a send, only on the card, or both as `send`/`onCard` (chosen: both).
- Home card: buttons added to `/help` (rejected: changes every `/help` reply, too long for a home screen) vs. a
  card of its own (chosen).

## Non-goals

Buttons that expire (#178); a home card in place of `/help`; a group-scoped card.
