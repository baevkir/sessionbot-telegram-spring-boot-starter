package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static io.github.baevkir.sessionbot.internal.CommandConstants.*;

/**
 * A {@link CallbackAction} record as a hidden command: its key, then its components as answers in
 * declaration order. The components are written with fixed rules, not through Jackson, so an app's mapper
 * settings never change what a button means. A {@code String} that is empty, equals the null marker or
 * starts with {@code ~} gets a leading {@code ~}, so no component is ever empty on the wire.
 */
@Slf4j
public final class ActionType {

    private static final String RESERVED_KEY_CHARACTERS = "/@?&#:%";
    private static final String STRING_ESCAPE = "~";
    private static final Map<Class<?>, Codec> CODECS = codecs();
    private static final ClassValue<ActionType> TYPES = new ClassValue<>() {
        @Override
        protected ActionType computeValue(Class<?> type) {
            return new ActionType(type);
        }
    };

    private final Class<?> type;
    private final String key;
    private final List<Component> components;
    private final Constructor<?> constructor;

    private ActionType(Class<?> type) {
        if (!type.isRecord()) {
            throw new IllegalArgumentException(type.getSimpleName()
                + " is not a record: a callback action is a record annotated @CallbackAction");
        }
        var annotation = type.getAnnotation(CallbackAction.class);
        if (annotation == null) {
            throw new IllegalArgumentException("The record " + type.getSimpleName() + " has no @CallbackAction");
        }
        checkKey(annotation.value(), type);
        this.type = type;
        this.key = annotation.value();
        this.components = Arrays.stream(type.getRecordComponents())
            .map(recordComponent -> component(type, recordComponent))
            .toList();
        this.constructor = canonicalConstructor(type);
    }

    /** The action type of a {@link CallbackAction} record; fails naming what is wrong with it. */
    public static ActionType of(Class<?> type) {
        return TYPES.get(type);
    }

    public String key() {
        return key;
    }

    public Class<?> type() {
        return type;
    }

    public int componentCount() {
        return components.size();
    }

    /** The components in declaration order, as they travel before the wire format escapes them. */
    public List<String> encode(Object action) {
        if (!type.isInstance(action)) {
            throw new IllegalArgumentException("Not a " + type.getSimpleName() + ": " + action);
        }
        return components.stream().map(component -> component.encode(action)).toList();
    }

    /**
     * The action the first answers give, a missing one being {@code null}; empty when a primitive
     * component is missing, a component does not decode or the record's constructor rejects the values.
     */
    public Optional<Object> decode(List<String> answers) {
        var values = new Object[components.size()];
        for (int i = 0; i < components.size(); i++) {
            var answer = i < answers.size() ? answers.get(i) : NULL_ANSWER;
            try {
                values[i] = components.get(i).decode(answer);
            } catch (RuntimeException ex) {
                log.debug("The answers {} do not decode to {}", answers, type.getSimpleName(), ex);
                return Optional.empty();
            }
        }
        try {
            return Optional.of(constructor.newInstance(values));
        } catch (ReflectiveOperationException ex) {
            log.debug("{} rejects the answers {}", type.getSimpleName(), answers, ex);
            return Optional.empty();
        }
    }

    /** The callback data of the action; fails naming the record when it is over Telegram's 64 bytes. */
    public String callbackData(Object action) {
        var data = data(action);
        var bytes = byteLength(data);
        if (bytes > MAX_CALLBACK_BYTES) {
            throw new IllegalArgumentException("The action " + type.getSimpleName() + " is " + bytes
                + " bytes as callback data, over Telegram's " + MAX_CALLBACK_BYTES + "-byte limit: " + data);
        }
        return data;
    }

    /** Whether the action's callback data is within Telegram's 64 bytes. */
    public boolean fits(Object action) {
        return byteLength(data(action)) <= MAX_CALLBACK_BYTES;
    }

    /** Fails unless the key can travel as a hidden command; whether it is taken is checked when it is registered. */
    static void checkKey(String key, Class<?> type) {
        var invalid = key.isEmpty() || key.chars()
            .anyMatch(character -> Character.isWhitespace(character) || RESERVED_KEY_CHARACTERS.indexOf(character) >= 0);
        if (invalid) {
            throw new IllegalArgumentException("The @CallbackAction key '" + key + "' of " + type.getSimpleName()
                + " is empty or holds whitespace or one of " + RESERVED_KEY_CHARACTERS);
        }
    }

    private String data(Object action) {
        var answers = encode(action).stream().map(WireFormat::encodeAnswer)
            .collect(Collectors.joining(PARAMETER_SEPARATOR));
        return COMMAND_START + key + (answers.isEmpty() ? "" : COMMAND_PARAMETERS_SEPARATOR + answers);
    }

    private static int byteLength(String data) {
        return data.getBytes(StandardCharsets.UTF_8).length;
    }

    private static Component component(Class<?> type, RecordComponent component) {
        var componentType = component.getType();
        var codec = componentType.isEnum() ? enumCodec(componentType) : CODECS.get(componentType);
        if (codec == null) {
            throw new IllegalArgumentException("The component '" + component.getName() + "' of " + type.getSimpleName()
                + " has the unsupported type " + componentType.getSimpleName()
                + "; supported are String, boolean, int, long, BigDecimal, UUID, LocalDate, their boxes and enums");
        }
        var accessor = component.getAccessor();
        ReflectionUtils.makeAccessible(accessor);
        return new Component(accessor, codec, componentType.isPrimitive());
    }

    private static Constructor<?> canonicalConstructor(Class<?> type) {
        var componentTypes = Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).toArray(Class<?>[]::new);
        try {
            return ReflectionUtils.accessibleConstructor(type, componentTypes);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("The record " + type.getSimpleName() + " has no canonical constructor", ex);
        }
    }

    private static Map<Class<?>, Codec> codecs() {
        Function<Object, String> plain = String::valueOf;
        var booleans = new Codec(plain, ActionType::readBoolean);
        var integers = new Codec(plain, Integer::valueOf);
        var longs = new Codec(plain, Long::valueOf);
        return Map.of(
            String.class, new Codec(ActionType::writeString, ActionType::readString),
            boolean.class, booleans,
            Boolean.class, booleans,
            int.class, integers,
            Integer.class, integers,
            long.class, longs,
            Long.class, longs,
            BigDecimal.class, new Codec(value -> ((BigDecimal) value).toPlainString(), BigDecimal::new),
            UUID.class, new Codec(plain, UUID::fromString),
            LocalDate.class, new Codec(value -> ((LocalDate) value).format(DateTimeFormatter.ISO_LOCAL_DATE), LocalDate::parse));
    }

    private static Codec enumCodec(Class<?> enumType) {
        return new Codec(value -> ((Enum<?>) value).name(), name -> Arrays.stream(enumType.getEnumConstants())
            .filter(constant -> ((Enum<?>) constant).name().equals(name))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(enumType.getSimpleName() + " has no constant " + name)));
    }

    private static String writeString(Object value) {
        var text = (String) value;
        return text.isEmpty() || text.equals(NULL_ANSWER) || text.startsWith(STRING_ESCAPE) ? STRING_ESCAPE + text : text;
    }

    private static Object readString(String answer) {
        return answer.startsWith(STRING_ESCAPE) ? answer.substring(STRING_ESCAPE.length()) : answer;
    }

    private static Object readBoolean(String answer) {
        return switch (answer) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Not a boolean: " + answer);
        };
    }

    /** How one component type is written and read back. */
    private record Codec(Function<Object, String> writer, Function<String, Object> reader) {
    }

    private record Component(Method accessor, Codec codec, boolean primitive) {

        String encode(Object action) {
            var value = ReflectionUtils.invokeMethod(accessor, action);
            return value == null ? NULL_ANSWER : codec.writer().apply(value);
        }

        Object decode(String answer) {
            if (answer.equals(NULL_ANSWER)) {
                if (primitive) {
                    throw new IllegalArgumentException("A primitive component is missing");
                }
                return null;
            }
            return codec.reader().apply(answer);
        }
    }
}
