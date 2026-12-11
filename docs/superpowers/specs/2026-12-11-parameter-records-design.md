# Parameter records: one record for a method's answers

Date: 2026-12-11 · Status: approved by the owner · Milestone 0.9.0

## Intent

A method with many `@Parameter`s, each with its own `@Rendering`, has a signature nobody can read. A record whose
components are the answers lets the method take one value, with the rendering of each answer declared on its
component.

This is the first of five steps toward forms: (1) parameter records, (2) answers addressed by position, so they can
come in any order, (3) renderers that return a `Screen`, (4) quick answers in the date and time renderers, (5) a
form: one card listing the record's fields, filled in any order, each field's prompt shown on the card. The record is
what a form will describe; this step is useful on its own and asks the fields one by one, as `@Parameter`s are asked
today.

## What a bot writes

```java
public record NewTask(
    String title,                                             // a required answer named "title"
    @Parameter(displayName = "{task.assignee:Assignee}",
        rendering = @Rendering(optionsProvider = Members.class, onlyOptions = true)) String assignee,
    @Parameter(required = false) LocalDate due) {}            // asked, with a skip button

@Component
public class TaskCommands {

    @OnCommand(value = "task", description = "New task")
    public Mono<Screen> create(NewTask task, User from) { ... }

    @OnCallback                                               // asked after the action's components
    public Mono<Response> copy(CopyTask action, NewTask task) { ... }
}

@BotCommand("order")
public class OrderCommand {

    public record Purchase(String product, @Parameter(required = false) Long count) {}

    @CommandMethod(arguments = "buy&{product}&{count}")       // components bind by name
    public Mono<SendMessage> buy(Purchase purchase) { ... }
}
```

## Behaviour

**Recognised without a marker.** A method parameter is a parameter record when its type is a record, it carries no
`@Parameter`, its type carries no `@CallbackAction`, and it is not one of the injected types (`UpdateWrapper`,
`Update`, `User`, `String chatId`, `DynamicParameters`, `CommandContext`; none is a record). A record parameter that
carries `@Parameter` stays one answer converted by Jackson, as today.

**Each component is an answer parameter.** `@Parameter` gains `ElementType.RECORD_COMPONENT` in its `@Target` and is
read from the record component, so it is found whatever canonical constructor the record declares (an annotation
that only targets `PARAMETER` reaches a compact or implicit constructor, not an explicit one). On a component it
means what it means on a method parameter: `value` (default: the component's name), `displayName` (default: the
component's name), `required`, `rendering`. A component without `@Parameter` is a required answer named after the
component, rendered by the default renderer. Component names come from the record, so no `-parameters` flag is
needed.

**Expanded in place.** A method's answer parameters are its `@Parameter`s and its records' components, in
declaration order, a record's components standing where the record stands. Everything that works per `@Parameter`
today works per component: the prompt and its renderer, options (`@RenderingOption`s, a provider, an enum's
constants, `onlyOptions`), the re-ask of a rejected answer (`param.notAnOption`, `param.invalid`), the skip of an
optional one, the null marker, the conversion by Jackson to the component's type. A `ParameterRenderer` sees the same
`ParameterRequest` it sees for a `@Parameter`.

**Bound as each kind of method binds.**

- `@CommandMethod`: by name; each component needs a `{name}` placeholder in the template, as a `@Parameter` does.
  Missing answers are asked in the template's order, so the order of the record's components does not matter here.
  That comes from a fix that lands first, on its own (chosen by the owner): today a `@CommandMethod` asks in
  declaration order while a prompted answer binds to the next position of the template, so a method whose
  `@Parameter`s are declared in another order than their placeholders binds a prompted answer to the wrong one.
- `@OnCommand`: the generated template holds the answer parameters in declaration order. The methods of one command
  are told apart by their number of answer parameters, components counted, and answers beyond the most any method
  takes are dropped, as for `@Parameter`s.
- `@OnCallback`: the answer parameters follow the action's components; a tap carrying more answers than components
  and answer parameters together is stale, as today.

**Built when every component has its answer.** The record is constructed through its canonical constructor
(accessible even when not public), a skipped optional component being `null`. An exception the constructor throws
(a compact constructor's validation) fails the command like an exception from the method: a `BotCommandException`
for the `ErrorHandler`s. No field is asked again.

## Startup checks

Each fails startup naming the command (or action) and the method, in the style of `TemplateChecks` and
`OnCommandChecks`, offline too (`CommandChecks`).

1. Everything `TemplateChecks`, `ParameterOptions` and `OnCommandChecks` check for a `@Parameter`, for each
   component: a missing `{name}` placeholder in a `@CommandMethod`'s template; options and a provider together;
   `onlyOptions` without options; a provider with no single bean (online only); two `@OnCommand` methods with the
   same number of answer parameters.
2. A name a record component takes is taken again by another answer parameter of the method (another component, or
   a `@Parameter`). Only names that involve a record are checked, so no existing bot fails.
3. A component of a primitive type with `required = false`: a skipped answer is `null`, which the constructor cannot
   take.
4. A `@CommandFallback` that takes a parameter record: the fallback has no template to bind it.
5. A parameter record whose type is generic (`record Pair<T>(T first)`): a type variable gives Jackson nothing to
   convert to.
6. A component of an injected type other than `String` (`UpdateWrapper`, `Update`, `User`, `DynamicParameters`,
   `CommandContext`): nothing is injected into a record, and the person's text never converts to one, so the
   command could never run. (Writer's call: every other mistake fails startup.)

## Goals, non-goals, anti-goals

- Goals: a method with many answers that reads as one value; each answer's rendering declared on its field;
  behaviour identical to the same answers as `@Parameter`s; the record a later form can describe.
- Non-goals: a record inside a record expanded (a record-typed component is one answer, converted by Jackson as any
  other); injected types inside a record; asking again for a field the constructor rejects; Bean Validation
  annotations; answers in any order and forms (steps 2 and 5); a marker annotation.
- Anti-goals: an existing bot behaving differently; a record whose answers bind to the wrong components without a
  startup failure.

## Compatibility

Additive. Today a record parameter without `@Parameter` fails at invocation ("Cannot resolve parameter"), so no
working bot has one; one with `@Parameter` keeps its meaning. Adding `RECORD_COMPONENT` to `@Parameter`'s `@Target`
changes nothing for existing uses. As with `@Parameter`s, reordering an `@OnCommand`'s or `@OnCallback`'s record
components reorders the positions its answers travel in, so buttons already sent with positional answers bind
differently. The README has this note only for action components today; it gains one for `@Parameter`s and
record components alike. CHANGELOG 0.9.0 "Added"; the README's
parameters section gains parameter records; CLAUDE.md's dispatch section names them.

## Approaches

- **Recognised implicitly (chosen by the owner).** No ceremony, which is the point; today such a parameter is an
  error, so nothing that works changes. Spring MVC binds a form object the same way.
- A marker on the method parameter (`@Answers NewTask task`): explicit where used, but ceremony on every method.
- A marker on the record type, symmetric with `@CallbackAction`: but how a record is asked (one by one, or as a
  form later) is the command's choice, not the data's; one record may be asked both ways by two commands.

## Left to the builder

The names of the internal pieces (how `MethodDescriptor` exposes the expanded answer parameters, a descriptor for
the record, a `ParameterDescriptor` built from a `RecordComponent`); one place that counts a method's answer
parameters for `HandlerMethods`, `MethodCommand`, `ActionCommand` and `OnCommandChecks`, which count `@Parameter`s
apart today; the exact startup messages; the README example.
