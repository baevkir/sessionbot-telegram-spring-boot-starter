package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Resolved;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A record a method takes in place of its components, each of them an answer; a card's components are its fields,
 * its groups flattened, and {@code cardForm} builds it.
 */
record ParameterRecord(Class<?> type, List<ParameterDescriptor> components, Constructor<?> constructor,
                       CardForm cardForm) {

    /**
     * A record parameter without {@code @Parameter} or {@code @Resolved} whose type is not a {@code @CallbackAction}.
     */
    static boolean isParameterRecord(java.lang.reflect.Parameter parameter) {
        var type = parameter.getType();
        return type.isRecord()
            && !parameter.isAnnotationPresent(Parameter.class)
            && !parameter.isAnnotationPresent(Resolved.class)
            && !type.isAnnotationPresent(CallbackAction.class);
    }

    static ParameterRecord of(Class<?> type) {
        var form = type.getAnnotation(Form.class);
        if (form != null && form.layout() == Form.Layout.CARD) {
            var card = CardForm.of(type);
            return new ParameterRecord(type, card.fields(), canonical(type), card);
        }
        var components = Arrays.stream(type.getRecordComponents()).map(ParameterDescriptor::ofComponent).toList();
        return new ParameterRecord(type, components, canonical(type), null);
    }

    /** The record type's canonical constructor, made accessible. */
    static Constructor<?> canonical(Class<?> type) {
        var componentTypes = Arrays.stream(type.getRecordComponents())
            .map(RecordComponent::getType)
            .toArray(Class<?>[]::new);
        try {
            var constructor = type.getDeclaredConstructor(componentTypes);
            ReflectionUtils.makeAccessible(constructor);
            return constructor;
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("A record without its canonical constructor: " + type.getName(), ex);
        }
    }

    /** Builds a record through {@code constructor}; its exception is rethrown as it is. */
    static Object instantiate(Constructor<?> constructor, List<Object> values) {
        try {
            return constructor.newInstance(values.toArray());
        } catch (InvocationTargetException ex) {
            var cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            // a checked one thrown sneakily, since a canonical constructor cannot declare it
            throw new UndeclaredThrowableException(cause);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot build " + constructor.getDeclaringClass().getName(), ex);
        }
    }

    /** Whether the record is a {@code @Form}: its fields are asked all at once. */
    boolean isForm() {
        return type.isAnnotationPresent(Form.class);
    }

    /** The card a {@code @Form(layout = CARD)} record is; empty for any other record. */
    Optional<CardForm> card() {
        return Optional.ofNullable(cardForm);
    }

    /** Builds the record, a card with every member shown; an exception of its constructor is rethrown as it is. */
    Object construct(List<Object> values) {
        return construct(values, Set.of());
    }

    /**
     * Builds the record, a card without the members at {@code hiddenPaths}; an exception of its constructor is rethrown
     * as it is.
     */
    Object construct(List<Object> values, Set<String> hiddenPaths) {
        if (cardForm != null) {
            return cardForm.construct(values, hiddenPaths);
        }
        return instantiate(constructor, values);
    }
}
