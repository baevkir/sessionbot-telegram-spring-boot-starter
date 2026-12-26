package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.Default;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.Group;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.form.FormSummary;
import io.github.baevkir.sessionbot.form.FormValue;
import io.github.baevkir.sessionbot.form.FormValues;
import org.springframework.context.ApplicationContext;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Objects;

import static io.github.baevkir.sessionbot.internal.RecordChecks.misconfigured;

/** Startup checks of a method's cards, and of the card-only annotations anywhere else. */
final class CardChecks {

    private static final List<Class<? extends Annotation>> CARD_ONLY = List.of(Default.class, ShowWhen.class,
        Group.class);

    private CardChecks() {
    }

    static void check(String commandId, MethodDescriptor method) {
        var records = method.getParameters().stream()
            .map(ParameterDescriptor::getParameterRecord)
            .filter(Objects::nonNull)
            .toList();
        for (var parameterRecord : records) {
            if (parameterRecord.card().isPresent()) {
                checkCardComponents(commandId, method, parameterRecord.type());
            } else {
                checkNoCardAnnotations(commandId, method, parameterRecord.type());
            }
        }
        var forms = method.getForms();
        if (forms.size() > 1 && method.getCard().isPresent()) {
            throw misconfigured(commandId, method, "it takes the forms " + forms.stream()
                .map(form -> form.type().getSimpleName()).toList() + ", but a method that takes a card takes one form");
        }
    }

    /** Every bean a method's card names exists; looked up only with {@code resolveBeans}. */
    static void checkBeans(String commandId, MethodDescriptor method, ApplicationContext applicationContext) {
        method.getCard().ifPresent(card -> {
            var form = card.type().getAnnotation(Form.class);
            requireBean(commandId, method, applicationContext, form.summary(), FormSummary.class,
                "@Form(summary) of " + card.type().getSimpleName());
            requireBean(commandId, method, applicationContext, form.values(), FormValues.class,
                "@Form(values) of " + card.type().getSimpleName());
            checkComponentBeans(commandId, method, applicationContext, card.type());
        });
    }

    private static void checkComponentBeans(String commandId, MethodDescriptor method,
                                            ApplicationContext applicationContext, Class<?> recordType) {
        for (var component : recordType.getRecordComponents()) {
            var where = "the component " + component.getName() + " of " + recordType.getSimpleName();
            var preset = component.getAnnotation(Default.class);
            if (preset != null) {
                requireBean(commandId, method, applicationContext, preset.provider(), FormValue.class,
                    where + " in @Default(provider)");
            }
            var showWhen = component.getAnnotation(ShowWhen.class);
            if (showWhen != null) {
                requireBean(commandId, method, applicationContext, showWhen.value(), null, where + " in @ShowWhen");
            }
            var group = component.getAnnotation(Group.class);
            if (group != null) {
                requireBean(commandId, method, applicationContext, group.values(), FormValues.class,
                    where + " in @Group(values)");
            }
            if (CardForm.isGroup(component)) {
                checkComponentBeans(commandId, method, applicationContext, component.getType());
            }
        }
    }

    private static void requireBean(String commandId, MethodDescriptor method, ApplicationContext applicationContext,
                                    Class<?> type, Class<?> none, String where) {
        if (type == none) {
            return;
        }
        if (applicationContext.getBeanNamesForType(type).length == 0) {
            throw misconfigured(commandId, method, where + " names " + type.getSimpleName()
                + ", but no bean of it exists; declare one");
        }
    }

    /** A card's group takes its starting values from {@code @Group(values)}, and only a record is a group. */
    private static void checkCardComponents(String commandId, MethodDescriptor method, Class<?> recordType) {
        for (var component : recordType.getRecordComponents()) {
            var where = "the component " + component.getName() + " of " + recordType.getSimpleName();
            var group = CardForm.isGroup(component);
            if (group && component.isAnnotationPresent(Default.class)) {
                throw misconfigured(commandId, method, where + " is a group with @Default; a group's starting "
                    + "values come from @Group(values)");
            }
            if (!group && component.isAnnotationPresent(Group.class)) {
                throw misconfigured(commandId, method, where + " has @Group, but only a record taken without "
                    + "@Parameter is a group");
            }
            var preset = component.getAnnotation(Default.class);
            if (preset != null && preset.value().length > 0 && preset.provider() != FormValue.class) {
                throw misconfigured(commandId, method, where + " has a @Default with both a value and a provider; "
                    + "give one");
            }
            if (preset != null && preset.value().length > 1) {
                throw misconfigured(commandId, method, where + " has a @Default of " + preset.value().length
                    + " values, but a field takes one value");
            }
            if (component.getType().isPrimitive() && component.isAnnotationPresent(ShowWhen.class)) {
                throw misconfigured(commandId, method, where + " is a primitive with @ShowWhen; a hidden field is "
                    + "null in the record, so give it a boxed type");
            }
            if (group) {
                checkCardComponents(commandId, method, component.getType());
            }
        }
    }

    /** A questionnaire or a plain parameter record takes none of a card's attributes and annotations. */
    private static void checkNoCardAnnotations(String commandId, MethodDescriptor method, Class<?> recordType) {
        var name = recordType.getSimpleName();
        var form = recordType.getAnnotation(Form.class);
        if (form != null) {
            if (!form.title().isEmpty()) {
                throw onlyACard(commandId, method, "the @Form " + name + " sets a title");
            }
            if (form.summary() != FormSummary.class) {
                throw onlyACard(commandId, method, "the @Form " + name + " sets a summary");
            }
            if (form.values() != FormValues.class) {
                throw onlyACard(commandId, method, "the @Form " + name + " sets values");
            }
        }
        for (var component : recordType.getRecordComponents()) {
            for (var annotation : CARD_ONLY) {
                if (component.isAnnotationPresent(annotation)) {
                    throw onlyACard(commandId, method, "the component " + component.getName() + " of " + name
                        + " has @" + annotation.getSimpleName());
                }
            }
        }
    }

    private static IllegalStateException onlyACard(String commandId, MethodDescriptor method, String problem) {
        return misconfigured(commandId, method, problem + ", which only a card takes: @Form(layout = CARD)");
    }
}
