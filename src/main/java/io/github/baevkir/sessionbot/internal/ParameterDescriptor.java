package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import io.github.baevkir.sessionbot.annotation.RenderingOption;
import io.github.baevkir.sessionbot.render.ParameterRenderer;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import org.springframework.util.StringUtils;

import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;

@Builder
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ParameterDescriptor {
    private Parameter parameter;
    private String name;
    private String displayName;
    private Class<?> parameterType;
    private boolean annotated;
    private boolean required;
    private String renderer;
    private Class<? extends ParameterRenderer> rendererType;
    private List<ParameterOption> options;
    /** {@code null} when the options do not come from a provider. */
    private Class<? extends OptionsProvider> optionsProvider;
    private boolean onlyOptions;

    public static ParameterDescriptorBuilder handleParameter(Parameter parameter) {
        var builder = ParameterDescriptor.builder()
            .parameter(parameter)
            .parameterType(parameter.getType());

        if (parameter.isAnnotationPresent(io.github.baevkir.sessionbot.annotation.Parameter.class)) {
            var parameterAnnotation = parameter.getAnnotation(io.github.baevkir.sessionbot.annotation.Parameter.class);
            var name = parameterAnnotation.value().isEmpty() ? parameter.getName() : parameterAnnotation.value();
            var fullName = parameterAnnotation.displayName().isEmpty() ? parameter.getName() : parameterAnnotation.displayName();
            builder
                .annotated(true)
                .name(name)
                .displayName(fullName)
                .required(parameterAnnotation.required())
                .renderer(parameterAnnotation.rendering().name())
                .rendererType(parameterAnnotation.rendering().type())
                .options(getRenderingOptions(parameterAnnotation.rendering().options()))
                .optionsProvider(parameterAnnotation.rendering().optionsProvider() == OptionsProvider.class
                    ? null : parameterAnnotation.rendering().optionsProvider())
                .onlyOptions(parameterAnnotation.rendering().onlyOptions());

        } else {
            builder.annotated(false)
                .name(parameter.getName())
                .displayName(parameter.getName())
                .required(true);
        }
        return builder;
    }

    private static List<ParameterOption> getRenderingOptions(RenderingOption[] renderingOptions) {
        return Arrays.stream(renderingOptions)
            .map(option -> new ParameterOption(option.value(),
                StringUtils.hasText(option.displayValue()) ? option.displayValue() : option.value()))
            .toList();
    }
}
