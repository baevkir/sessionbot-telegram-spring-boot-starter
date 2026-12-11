package io.github.baevkir.sessionbot.internal;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** The parameters a method takes as answers: each {@code @Parameter} one and each parameter record's components. */
final class AnswerParameters {

    private AnswerParameters() {
    }

    static List<ParameterDescriptor> of(List<ParameterDescriptor> parameters) {
        return parameters.stream()
            .flatMap(parameter -> {
                if (parameter.getParameterRecord() != null) {
                    return parameter.getParameterRecord().components().stream();
                }
                return parameter.isAnnotated() ? Stream.of(parameter) : Stream.empty();
            })
            .toList();
    }

    static List<ParameterDescriptor> of(Method method) {
        return of(Arrays.stream(method.getParameters())
            .map(parameter -> ParameterDescriptor.handleParameter(parameter).build())
            .toList());
    }

    static int count(Method method) {
        return of(method).size();
    }
}
