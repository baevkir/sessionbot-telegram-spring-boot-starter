package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A command's parameter options: from a provider bean, from the annotation, or from an enum's constants. A command
 * whose options are misconfigured fails at startup, like a missing guard.
 */
public final class ParameterOptions {

    private final Map<Class<? extends OptionsProvider>, OptionsProvider> providers = new HashMap<>();

    public ParameterOptions(String commandId, Collection<MethodDescriptor> methods, ApplicationContext applicationContext) {
        for (MethodDescriptor method : methods) {
            for (ParameterDescriptor parameter : method.getParameters()) {
                if (parameter.isAnnotated()) {
                    check(commandId, method, parameter, applicationContext);
                }
            }
        }
    }

    /** Whether only the options are accepted: {@code onlyOptions}, or an enum. */
    public boolean restricted(ParameterDescriptor parameter) {
        return parameter.isOnlyOptions() || parameter.getParameterType().isEnum();
    }

    /** The provider's options, else the annotation's, else the enum's constants, else none. */
    public Mono<List<ParameterOption>> of(ParameterDescriptor parameter, CommandContext context) {
        if (parameter.getOptionsProvider() != null) {
            return Flux.from(providers.get(parameter.getOptionsProvider()).options(context)).collectList();
        }
        if (!parameter.getOptions().isEmpty()) {
            return Mono.just(parameter.getOptions());
        }
        if (parameter.getParameterType().isEnum()) {
            return Mono.just(enumOptions(parameter.getParameterType()));
        }
        return Mono.just(List.of());
    }

    private void check(String commandId, MethodDescriptor method, ParameterDescriptor parameter,
                       ApplicationContext applicationContext) {
        var provider = parameter.getOptionsProvider();
        if (provider != null && !parameter.getOptions().isEmpty()) {
            throw misconfigured(commandId, method, parameter, "has both options and an options provider");
        }
        if (parameter.isOnlyOptions() && provider == null && parameter.getOptions().isEmpty()
            && !parameter.getParameterType().isEnum()) {
            throw misconfigured(commandId, method, parameter, "accepts only options but has none");
        }
        if (provider != null && !providers.containsKey(provider)) {
            try {
                providers.put(provider, applicationContext.getBean(provider));
            } catch (BeansException ex) {
                throw new IllegalStateException(message(commandId, method, parameter,
                    "takes its options from " + provider.getName() + ", but no single bean of that type exists"), ex);
            }
        }
    }

    private static List<ParameterOption> enumOptions(Class<?> type) {
        return Arrays.stream(type.getEnumConstants())
            .map(constant -> new ParameterOption(((Enum<?>) constant).name(), constant.toString()))
            .toList();
    }

    private static IllegalStateException misconfigured(String commandId, MethodDescriptor method,
                                                       ParameterDescriptor parameter, String problem) {
        return new IllegalStateException(message(commandId, method, parameter, problem));
    }

    private static String message(String commandId, MethodDescriptor method, ParameterDescriptor parameter, String problem) {
        return "Command '" + commandId + "', method " + method.getMethod().getName()
            + ": parameter '" + parameter.getName() + "' " + problem;
    }
}
