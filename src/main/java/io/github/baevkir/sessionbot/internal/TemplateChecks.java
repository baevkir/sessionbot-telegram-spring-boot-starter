package io.github.baevkir.sessionbot.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Startup checks of a command's {@code @CommandMethod} templates, so a mistake fails startup instead of the first
 * caller: every {@code @Parameter} needs its placeholder, and no two methods may match the same answers with the same
 * score, since the matcher would then pick one by an order the JVM does not define. A placeholder without a
 * {@code @Parameter} is a slot the method reads another way, through the context's answers.
 */
final class TemplateChecks {

    private static final String ANY_ANSWER = "…";

    private TemplateChecks() {
    }

    static void check(String commandId, Collection<MethodDescriptor> methods) {
        methods.forEach(method -> checkParameters(commandId, method));
        var ordered = List.copyOf(methods);
        var templates = ordered.stream().map(MethodDescriptor::getTemplate).toList();
        for (int i = 0; i < ordered.size(); i++) {
            for (int j = i + 1; j < ordered.size(); j++) {
                checkTie(commandId, ordered.get(i), ordered.get(j), templates);
            }
        }
    }

    /** Fails when the fallback has a {@code @Parameter}, which no template could bind. */
    static void checkFallback(String commandId, MethodDescriptor fallback) {
        fallback.getParameters().stream()
            .filter(ParameterDescriptor::isAnnotated)
            .map(ParameterDescriptor::getName)
            .findFirst()
            .ifPresent(name -> {
                throw misconfigured(commandId, fallback, "the @CommandFallback takes no @Parameter, since it has no "
                    + "template to bind one, but " + name + " is one");
            });
    }

    private static void checkParameters(String commandId, MethodDescriptor method) {
        var placeholders = method.getPlaceholderIndexes().keySet();
        method.getParameters().stream()
            .filter(ParameterDescriptor::isAnnotated)
            .map(ParameterDescriptor::getName)
            .filter(name -> !placeholders.contains(name))
            .findFirst()
            .ifPresent(name -> {
                throw misconfigured(commandId, method, "the @Parameter " + name + " has no {" + name + "} in the template '"
                    + method.getArguments() + "'");
            });
    }

    private static void checkTie(String commandId, MethodDescriptor first, MethodDescriptor second,
                                 List<List<String>> templates) {
        tie(first.getTemplate(), second.getTemplate(), templates).ifPresent(answers -> {
            throw new IllegalStateException("Command '" + commandId + "', methods " + first.getMethod().getName()
                + " and " + second.getMethod().getName() + ": the templates '" + first.getArguments() + "' and '"
                + second.getArguments() + "' match the answers '" + answers
                + "' equally, so which one runs is undefined; tell them apart with a literal");
        });
    }

    /**
     * Answers both templates match with the same score and no other template outscores them on, as an example;
     * empty when there are none. A template scoring higher that matches every answer list the two do wins those, up to
     * its own length.
     */
    private static Optional<String> tie(List<String> one, List<String> other, List<List<String>> templates) {
        var score = MethodMatcher.score(one);
        if (score != MethodMatcher.score(other)) {
            return Optional.empty();
        }
        var count = Math.max(1, Math.max(literalEnd(one), literalEnd(other)));
        var shorter = Math.min(one.size(), other.size());
        if (count > shorter) {
            return Optional.empty();
        }
        var fixed = new ArrayList<String>();
        for (int i = 0; i < count; i++) {
            var literal = literalAt(one, i);
            var otherLiteral = literalAt(other, i);
            if (literal != null && otherLiteral != null && !literal.equals(otherLiteral)) {
                return Optional.empty();
            }
            fixed.add(literal != null ? literal : otherLiteral);
        }
        var settledUpTo = templates.stream()
            .filter(template -> MethodMatcher.score(template) > score && matchesAll(template, fixed))
            .mapToInt(List::size)
            .max()
            .orElse(0);
        var answerCount = Math.max(count, settledUpTo + 1);
        if (answerCount > shorter) {
            return Optional.empty();
        }
        var answers = new ArrayList<String>();
        for (int i = 0; i < answerCount; i++) {
            answers.add(i < fixed.size() && fixed.get(i) != null ? fixed.get(i) : ANY_ANSWER);
        }
        return Optional.of(String.join(CommandConstants.PARAMETER_SEPARATOR, answers));
    }

    /** Whether the template matches every answer list with these literals at their positions ({@code null}: any answer). */
    private static boolean matchesAll(List<String> template, List<String> fixed) {
        for (int i = 0; i < template.size(); i++) {
            var literal = literalAt(template, i);
            if (literal != null && (i >= fixed.size() || !literal.equals(fixed.get(i)))) {
                return false;
            }
        }
        return true;
    }

    /** One past the template's last literal: the fewest answers that reach every literal. */
    private static int literalEnd(List<String> template) {
        for (int i = template.size() - 1; i >= 0; i--) {
            if (!MethodMatcher.isPlaceHolder(template.get(i))) {
                return i + 1;
            }
        }
        return 0;
    }

    private static String literalAt(List<String> template, int index) {
        var part = template.get(index);
        return MethodMatcher.isPlaceHolder(part) ? null : part;
    }

    private static IllegalStateException misconfigured(String commandId, MethodDescriptor method, String problem) {
        return new IllegalStateException("Command '" + commandId + "', method " + method.getMethod().getName() + ": "
            + problem);
    }
}
