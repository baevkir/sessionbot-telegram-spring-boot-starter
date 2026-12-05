# Startup checks of @CommandMethod templates (#48)

Date: 2026-12-05 · Status: approved by the owner · Milestone 0.4.0

## Intent

A mistake in a `@CommandMethod` template shows only when someone reaches the method: a `@Parameter` with no
placeholder fails an `Assert` at call time, and two templates that score alike are picked by the order of
`Class.getMethods()`, which the JVM does not define. Each should fail startup, naming the command and the method.

## Checks (where commands are built, next to `ParameterOptions`' checks)

1. A `@Parameter` with no placeholder of its name (the default method's empty template included).
2. Two methods of one command that can match the same answers with the same score, as `MethodMatcher` scores
   them (a literal +10, a placeholder −1): equal scores, literals that agree where both templates have one, and an
   answer count both accept (at least past their last literal, at most the shorter length; zero answers only when
   the command has no default method, which wins there). This is wider than "the same shape" in the issue:
   `x&{a}` and `{b}&y` both match `x&y`. A method scoring higher that matches every answer list the two do wins
   those, up to its own length, so `lang&{code}` and `{section}&reset` beside `lang&reset` do not tie.

A `{placeholder}` with no `@Parameter` is not checked (dropped after the review, owner's decision): it is a slot the
method reads another way, through `CommandContext.getAnswers()`, which works today; a typo such as `{prodcut}` next
to `@Parameter("product")` is still caught by check 1.

Messages follow `ParameterOptions`: `Command 'order', method buy: …`; a tie names both methods, both templates and
an example of the answers.

## Not checked

`@OnCallback` methods (their templates are generated, consistent by construction); a context without a token
(no command is built, as for the other startup checks).

## Compatibility

A bot with such a template stops starting. The family-iot bots (117 commands, 169 methods) and the library's own
test fixtures were scanned: none is affected. The CHANGELOG says so.

## Approaches

- Fail startup (chosen, as the issue asks): the mistakes are latent bugs, and no known bot has one.
- Log a warning: keeps a broken bot starting, but a warning at startup is easy to miss, and a tie stays undefined.
