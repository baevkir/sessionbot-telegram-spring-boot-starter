# Ask again when an answer cannot be converted (#49)

Date: 2026-12-05 · Status: approved by the owner · Milestone 0.4.0

## Intent

A typed `abc` for a `Long` parameter, or a date that does not parse, fails the command with Jackson's conversion
error: the user gets the generic error reply and the conversation ends. Instead the answer should be dropped and
the parameter asked again with a hint, the way #44 handles an answer outside the options.

## Design

- `CommandsDispatcher.rejectedAnswer`, which already finds the first answer outside its options, also tries to
  convert each checked answer to its parameter's type, with the same `mapper.convertValue` the invocation uses. The
  first answer that fails either check is rejected; `DispatcherBotCommand` drops it and the ones after it
  (`dropAnswersFrom`) and asks again, as today.
- The hint depends on why: an answer outside the options (an `onlyOptions` parameter, or an enum) keeps
  `param.notAnOption`; an answer that does not convert gets the new label `param.invalid`:
  - en: "Please enter a valid value for the field '{0}'."
  - uk: "Будь ласка, введіть коректне значення для поля '{0}'."
  - ru: "Пожалуйста, введите корректное значение для поля '{0}'."
- The prompt is the parameter's own renderer, so a date picker or yes/no keyboard is shown again.
- The rejected answer is not echoed: the user sees their message just above, and it may be long.
- A tapped answer that does not convert is the bot's own button value (a misconfigured parameter), so it is logged
  at WARN with the cause; a typed one at DEBUG. Any runtime exception of the conversion counts as not converting
  (a custom deserializer may throw one Jackson does not wrap).
- An empty answer and the null marker are not checked: the invocation handles them as before (the null marker,
  and an empty answer to a number, boolean or date, is a missing answer asked with `param.missing`). It applies to
  `@Parameter`s of commands and of `@OnCallback` handlers alike (an action's components are not `@Parameter`s).

## Not done

Type-specific hints ("enter a number", "a date like …"): the owner chose the generic one.

## Compatibility

A bot whose `ErrorHandler` caught these conversion errors no longer gets them; the user is asked again instead. The
CHANGELOG says so under Changed.

## Approaches

- Check in `rejectedAnswer`, before the invocation (chosen): reuses #44's drop-and-ask path and its prompt.
- Catch the conversion error inside `invoke`: the conversation's answers are already committed there, so it would
  need its own drop-and-ask path.
