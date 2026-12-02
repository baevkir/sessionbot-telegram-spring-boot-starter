# Choices: options from the annotation, an enum or a provider

Date: 2026-12-02
Status: approved (approach B by the owner; the details below are the implementer's calls)
Issue: #44 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive; existing options keep their behaviour)

## Problem

The owner wants a parameter that offers a list of options and accepts only them: convenient for the
person in the chat (tap, don't type) and easy for the developer to extend. Today
`@Rendering(options = ...)` renders buttons, but:

- a typed answer or a forged callback outside the options is accepted;
- options are static, so family-iot writes its own renderer (`PlanParameterRenderer`) to offer the
  caller's own plans;
- an enum parameter is prompted as free text, and a wrong constant fails the command (Jackson's
  conversion error) instead of asking again;
- every option button shares one row.

## Goals

- Options from three sources: the annotation (as today), a parameter's enum constants, or an
  `OptionsProvider` bean that computes them from the conversation.
- `onlyOptions`: an answer outside the options is not accepted; the parameter is asked again with a
  hint to choose an option.
- Option buttons wrap.

## Non-goals

- No paging of long option lists; a keyboard holds at most 100 buttons, so a provider returns fewer.
- No multi-select.
- No re-asking for other conversion failures (`abc` for a `Long` still fails the command).
- No matching of a typed label to its value: a typed answer must be the value itself.
- No i18n of enum labels beyond `toString()`.

## Approaches

- **A. Annotation and enum only.** Simple, all static; family-iot keeps its own renderer.
- **B. A, plus an `OptionsProvider` bean for options computed at runtime** (chosen). Covers the caller's
  own records; the provider is called again to check an answer.
- **C. Provider only.** One mechanism, but even "yes / no / later" needs a bean.

## Design

### Declaring options

```java
@Parameter(value = "size", rendering = @Rendering(options = {
        @RenderingOption(value = "s", displayValue = "Small"),
        @RenderingOption(value = "m", displayValue = "Medium")}, onlyOptions = true)) String size

@Parameter("color") Color color                 // an enum: its constants are the options; an answer must convert to one

@Parameter(value = "plan", rendering = @Rendering(optionsProvider = PlanOptions.class, onlyOptions = true)) String plan
```

- `Rendering.optionsProvider()`: `Class<? extends OptionsProvider>`, default `OptionsProvider.class`
  (none), like `type()`.
- `Rendering.onlyOptions()`: `boolean`, default `false`, so existing options stay suggestions
  (family-iot's `GKeepCommand` offers 1–5 and may rely on free text).
- `io.github.baevkir.sessionbot.render.OptionsProvider`, a functional interface:
  `Publisher<ParameterOption> options(CommandContext context)`. A Spring bean, looked up by type. It is
  called when the parameter is asked for and again when it is answered.
- An enum parameter's options are its constants: the value as Jackson writes it (amended after review:
  `name()` broke `@JsonProperty` / `@JsonValue` enums), the label `toString()`.
- Precedence is not needed: setting both `options` and `optionsProvider` fails startup, as does
  `onlyOptions` with no source (no options, no provider, not an enum) and a provider type without a
  unique bean. Each message names the command and the parameter. Implementer's call: fail fast, like
  guards.

### Asking

The dispatcher resolves the options (provider, annotation or enum) before rendering and passes them in
`ParameterRequest.options`. `TextParameterRenderer` (what the default renderer uses for anything that
is not a date, a time or a boolean) lays the buttons out three to a row, labels resolved through
`BotLabels` as today, then the skip row for an optional parameter.

### Accepting only the options

A parameter is restricted when `onlyOptions` is set (the answer must be an option's value) or its type
is an enum (amended after review: the answer must convert to a constant, so an enum with its own renderer
or partial options keeps working). Before the command method
is matched and invoked, the dispatcher checks every restricted parameter that has an answer, in
placeholder order. An optional parameter's empty answer (a skip) or null marker is not checked; a required one's is. The first answer that is
not one of the options' values (exact match):

- is dropped, together with every answer after it (`ConversationState.dropAnswersFrom(index)`, which
  commits the pending answers first), so the next answer fills its place;
- the conversation goes into progress, and the parameter is asked again with the new label
  `param.notAnOption` ("Please choose one of the options for the field ''{0}''." / «Будь ласка, оберіть
  один із варіантів для поля ''{0}''.» / «Пожалуйста, выберите один из вариантов для поля ''{0}''.»).

The check is reactive (a provider answers with a `Publisher`), so `DispatcherBotCommand.process` now
decides inside its publisher: rejected → re-ask; otherwise the existing flow. Its state changes happen
on subscription instead of on the call; the update handler subscribes at once, so nothing observes the
difference. This covers answers typed, tapped, forged, or carried by the opening command
(`/order?size&xl`).

### Docs

README: a "Choices" subsection under "Parameters". CHANGELOG 0.3.0: Added (provider, `onlyOptions`,
enum options, the label); Changed (an enum parameter is offered its constants and asked again on a wrong
one; option buttons wrap three to a row). CLAUDE.md: the renderers section.

## Tests

- Descriptor: the two new attributes are read; their defaults.
- Options: annotation, enum (name / `toString()`), provider (gets the context); restricted for
  `onlyOptions` and enums, not for plain options; the three startup failures.
- Rendering: a prompt for an enum and for a provider parameter carries their options as buttons; five
  options wrap into rows of three and two.
- End to end through the update handler: a typed answer outside `onlyOptions` options is asked again
  with the hint and the method does not run, then a tap on an option runs it; an invalid answer in the
  opening command is asked again; a wrong enum constant is asked again; a provider-restricted answer is
  checked against the provider; plain options still accept free text; a skipped optional restricted
  parameter is not rejected.
- `dropAnswersFrom` commits pending answers and truncates; the new label in Ukrainian.
