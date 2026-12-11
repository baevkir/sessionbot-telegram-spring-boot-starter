package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.DynamicParameters;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.Parameter;
import org.springframework.util.ClassUtils;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Startup checks of a method's parameter records, so a mistake in one fails startup instead of the first caller. */
final class RecordChecks {

    private static final Set<Class<?>> INJECTED_TYPES = Set.of(UpdateWrapper.class, Update.class, User.class,
        DynamicParameters.class, CommandContext.class);

    private RecordChecks() {
    }

    static void check(String commandId, MethodDescriptor method) {
        var records = method.getParameters().stream()
            .map(ParameterDescriptor::getParameterRecord)
            .filter(Objects::nonNull)
            .toList();
        records.forEach(parameterRecord -> checkRecord(commandId, method, parameterRecord));
        checkNames(commandId, method, records);
    }

    /** A {@code @CommandFallback} has no template to bind a record's components to. */
    static void checkFallback(String commandId, MethodDescriptor fallback) {
        fallback.getParameters().stream()
            .map(ParameterDescriptor::getParameterRecord)
            .filter(Objects::nonNull)
            .findFirst()
            .ifPresent(parameterRecord -> {
                throw misconfigured(commandId, fallback, "the @CommandFallback takes no parameter record, since it has "
                    + "no template to bind its components, but " + parameterRecord.type().getSimpleName() + " is one");
            });
    }

    private static void checkRecord(String commandId, MethodDescriptor method, ParameterRecord parameterRecord) {
        var recordName = parameterRecord.type().getSimpleName();
        if (parameterRecord.type().getTypeParameters().length > 0) {
            throw misconfigured(commandId, method, "the record " + recordName
                + " is generic, so its components' types are not known; give it concrete ones");
        }
        for (var component : parameterRecord.components()) {
            var type = component.getParameterType();
            if (type.isPrimitive() && !component.isRequired()) {
                throw misconfigured(commandId, method, "the component " + component.getName() + " of " + recordName
                    + " is optional but primitive, so a skipped answer cannot be null; use "
                    + ClassUtils.resolvePrimitiveIfNecessary(type).getSimpleName() + " instead");
            }
            if (INJECTED_TYPES.contains(type)) {
                throw misconfigured(commandId, method, "the component " + component.getName() + " of " + recordName
                    + " is a " + type.getSimpleName() + ", which is not an answer; take it as a parameter of the method");
            }
        }
        for (var recordComponent : parameterRecord.type().getRecordComponents()) {
            var type = recordComponent.getType();
            if (type.isRecord() && !recordComponent.isAnnotationPresent(Parameter.class)) {
                throw misconfigured(commandId, method, "the component " + recordComponent.getName() + " of "
                    + recordName + " is the record " + type.getSimpleName() + ", which is not expanded into answers; "
                    + "take " + type.getSimpleName() + " as a parameter of the method, or give the component a "
                    + "@Parameter if one answer's text converts to it");
            }
        }
    }

    /** A record's component and another answer parameter of one name would both read one answer. */
    private static void checkNames(String commandId, MethodDescriptor method, List<ParameterRecord> records) {
        var componentNames = records.stream()
            .flatMap(parameterRecord -> parameterRecord.components().stream())
            .map(ParameterDescriptor::getName)
            .collect(Collectors.toSet());
        var names = new HashSet<String>();
        method.getAnswerParameters().stream()
            .map(ParameterDescriptor::getName)
            .filter(name -> !names.add(name) && componentNames.contains(name))
            .findFirst()
            .ifPresent(name -> {
                throw misconfigured(commandId, method, "the answer " + name
                    + " is taken twice, by a record's component and another parameter; give each its own name");
            });
    }

    private static IllegalStateException misconfigured(String commandId, MethodDescriptor method, String problem) {
        return new IllegalStateException("Command '" + commandId + "', method " + method.getMethod().getName() + ": "
            + problem);
    }
}
