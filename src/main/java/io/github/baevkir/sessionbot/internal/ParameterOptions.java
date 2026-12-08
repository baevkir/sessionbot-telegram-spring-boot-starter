package io.github.baevkir.sessionbot.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.error.BotCommandException;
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
    private final ObjectMapper mapper;

    public ParameterOptions(String commandId, Collection<MethodDescriptor> methods, ApplicationContext applicationContext,
                            ObjectMapper mapper) {
        this(commandId, methods, applicationContext, mapper, true);
    }

    /** Without {@code resolveBeans} the providers are not looked up, so only what the code declares is checked. */
    public ParameterOptions(String commandId, Collection<MethodDescriptor> methods,
                            ApplicationContext applicationContext, ObjectMapper mapper, boolean resolveBeans) {
        this.mapper = mapper;
        for (MethodDescriptor method : methods) {
            for (ParameterDescriptor parameter : method.getParameters()) {
                if (parameter.isAnnotated()) {
                    check(commandId, method, parameter, applicationContext, resolveBeans);
                }
            }
        }
    }

    /** The provider's options, else the annotation's, else the enum's constants, else none. */
    public Mono<List<ParameterOption>> of(ParameterDescriptor parameter, CommandContext context) {
        if (parameter.getOptionsProvider() != null) {
            return Flux.from(providers.get(parameter.getOptionsProvider()).options(context))
                .collectList()
                .onErrorMap(error -> error instanceof BotCommandException ? error : new BotCommandException(context, error));
        }
        if (!parameter.getOptions().isEmpty()) {
            return Mono.just(parameter.getOptions());
        }
        if (parameter.getParameterType().isEnum()) {
            return Mono.just(enumOptions(parameter.getParameterType()));
        }
        return Mono.just(List.of());
    }

    /**
     * Whether an answer is accepted: with {@code onlyOptions}, when it is one of the options' values; for an enum,
     * when it converts to a constant; otherwise always.
     */
    public Mono<Boolean> accepts(ParameterDescriptor parameter, String answer, CommandContext context) {
        if (parameter.isOnlyOptions()) {
            return of(parameter, context)
                .map(options -> options.stream().anyMatch(option -> option.value().equals(answer)));
        }
        if (parameter.getParameterType().isEnum()) {
            return Mono.just(converts(answer, parameter.getParameterType()));
        }
        return Mono.just(true);
    }

    private void check(String commandId, MethodDescriptor method, ParameterDescriptor parameter,
                       ApplicationContext applicationContext, boolean resolveBeans) {
        var provider = parameter.getOptionsProvider();
        if (provider != null && !parameter.getOptions().isEmpty()) {
            throw misconfigured(commandId, method, parameter, "has both options and an options provider");
        }
        if (parameter.isOnlyOptions() && provider == null && parameter.getOptions().isEmpty()
            && !parameter.getParameterType().isEnum()) {
            throw misconfigured(commandId, method, parameter, "accepts only options but has none");
        }
        if (resolveBeans && provider != null && !providers.containsKey(provider)) {
            try {
                providers.put(provider, applicationContext.getBean(provider));
            } catch (BeansException ex) {
                throw new IllegalStateException(message(commandId, method, parameter,
                    "takes its options from " + provider.getName() + ", but no single bean of that type exists"), ex);
            }
        }
    }

    /** Each constant as Jackson writes it, so the value converts back the way the answer will. */
    private List<ParameterOption> enumOptions(Class<?> type) {
        return Arrays.stream(type.getEnumConstants())
            .map(constant -> new ParameterOption(mapper.convertValue(constant, String.class), constant.toString()))
            .toList();
    }

    private boolean converts(String answer, Class<?> type) {
        try {
            return mapper.convertValue(answer, type) != null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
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
