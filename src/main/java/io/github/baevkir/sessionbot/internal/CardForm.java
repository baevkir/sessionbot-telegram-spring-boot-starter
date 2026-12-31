package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.Default;
import io.github.baevkir.sessionbot.annotation.Group;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.form.FormCondition;
import io.github.baevkir.sessionbot.form.FormValues;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A {@code @Form(layout = CARD)} record as members: its fields, and its groups, which are record-typed components
 * without {@code @Parameter} whose own components are fields too. The fields flatten depth-first, each named by its
 * path, so each is one answer position.
 */
final class CardForm {

    private final Class<?> type;
    private final List<Member> members;
    private final List<ParameterDescriptor> fields;
    private final Map<Class<?>, Constructor<?>> constructors;

    private CardForm(Class<?> type, List<Member> members, Map<Class<?>, Constructor<?>> constructors) {
        this.type = type;
        this.members = members;
        this.constructors = constructors;
        var flat = new ArrayList<ParameterDescriptor>();
        collectFields(members, flat);
        this.fields = List.copyOf(flat);
    }

    static CardForm of(Class<?> type) {
        var constructors = new HashMap<Class<?>, Constructor<?>>();
        return new CardForm(type, membersOf(type, "", constructors), Map.copyOf(constructors));
    }

    /** Whether a component of a card is a group: a record type taken without {@code @Parameter}. */
    static boolean isGroup(RecordComponent component) {
        return component.getType().isRecord() && !component.isAnnotationPresent(Parameter.class);
    }

    /** Whether the member at {@code path}, or a group it is in, is among {@code hiddenPaths}. */
    static boolean isHidden(String path, Set<String> hiddenPaths) {
        return hiddenPaths.stream()
            .anyMatch(hiddenPath -> path.equals(hiddenPath) || path.startsWith(hiddenPath + "."));
    }

    Class<?> type() {
        return type;
    }

    /** The fields depth-first in declaration order, each named by its path. */
    List<ParameterDescriptor> fields() {
        return fields;
    }

    List<Member> members() {
        return members;
    }

    /**
     * Builds the record from the fields' values in {@link #fields()} order: a member whose path is hidden is
     * {@code null}, a hidden group's fields unread. A constructor's exception is rethrown as it is.
     */
    Object construct(List<Object> fieldValues, Set<String> hiddenPaths) {
        return build(type, members, fieldValues.iterator(), hiddenPaths);
    }

    private Object build(Class<?> recordType, List<Member> recordMembers, Iterator<Object> values, Set<String> hidden) {
        var arguments = new ArrayList<>();
        for (var member : recordMembers) {
            var shown = !hidden.contains(member.path());
            switch (member) {
                case Field field -> {
                    var value = values.next();
                    arguments.add(shown ? value : null);
                }
                case Section section -> {
                    if (shown) {
                        arguments.add(build(section.type(), section.members(), values, hidden));
                    } else {
                        skip(section.members(), values);
                        arguments.add(null);
                    }
                }
            }
        }
        return ParameterRecord.instantiate(constructors.get(recordType), arguments);
    }

    private static void skip(List<Member> skipped, Iterator<Object> values) {
        for (var member : skipped) {
            switch (member) {
                case Field field -> values.next();
                case Section section -> skip(section.members(), values);
            }
        }
    }

    private static List<Member> membersOf(Class<?> recordType, String prefix,
                                          Map<Class<?>, Constructor<?>> constructors) {
        constructors.put(recordType, ParameterRecord.canonical(recordType));
        var result = new ArrayList<Member>();
        for (var component : recordType.getRecordComponents()) {
            var showWhen = Optional.ofNullable(component.getAnnotation(ShowWhen.class))
                .<Class<? extends FormCondition>>map(ShowWhen::value);
            if (isGroup(component)) {
                var path = pathOf(prefix, component.getName());
                result.add(new Section(path, component.getType(), groupValues(component), showWhen,
                    membersOf(component.getType(), path, constructors)));
            } else {
                var parameter = ParameterDescriptor.ofComponent(component, prefix);
                result.add(new Field(parameter, parameter.getName(), component.getName(),
                    Optional.ofNullable(component.getAnnotation(Default.class)), showWhen));
            }
        }
        return List.copyOf(result);
    }

    @SuppressWarnings("rawtypes")
    private static Optional<Class<? extends FormValues>> groupValues(RecordComponent component) {
        return Optional.ofNullable(component.getAnnotation(Group.class))
            .<Class<? extends FormValues>>map(Group::values)
            .filter(values -> values != FormValues.class);
    }

    private static String pathOf(String prefix, String name) {
        return prefix.isEmpty() ? name : prefix + "." + name;
    }

    private static void collectFields(List<Member> collected, List<ParameterDescriptor> target) {
        for (var member : collected) {
            switch (member) {
                case Field field -> target.add(field.parameter());
                case Section section -> collectFields(section.members(), target);
            }
        }
    }

    /** A card's field or group, by its path. */
    sealed interface Member permits Field, Section {

        String path();

        Optional<Class<? extends FormCondition>> showWhen();
    }

    /** A field: one answer position; {@code component} is its record component's name, which a path may rename. */
    record Field(ParameterDescriptor parameter, String path, String component, Optional<Default> preset,
                 Optional<Class<? extends FormCondition>> showWhen) implements Member {
    }

    /** A group: a section of the card, built as its own record. */
    @SuppressWarnings("rawtypes")
    record Section(String path, Class<?> type, Optional<Class<? extends FormValues>> values,
                   Optional<Class<? extends FormCondition>> showWhen, List<Member> members) implements Member {
    }
}
