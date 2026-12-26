package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.BotCommand;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.Default;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.Group;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.form.FormCondition;
import io.github.baevkir.sessionbot.form.FormContext;
import io.github.baevkir.sessionbot.form.FormSummary;
import io.github.baevkir.sessionbot.form.FormValue;
import io.github.baevkir.sessionbot.form.FormValues;
import io.github.baevkir.sessionbot.render.ParameterRequest;
import io.github.baevkir.sessionbot.render.ScreenParameterRenderer;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SuppressWarnings("removal")
class CardChecksTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.registerBean(Always.class, Always::new);
        context.registerBean(Today.class, Today::new);
        context.registerBean(WhenValues.class, WhenValues::new);
        context.registerBean(TaskValues.class, TaskValues::new);
        context.registerBean(Line.class, Line::new);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void aValidCardPasses() {
        assertThatCode(() -> new CommandsDispatcher(new CardCommand(), context)).doesNotThrowAnyException();
    }

    @Test
    void aTitleOnAQuestionsFormFails() {
        assertFails(new TitledCommand(), "Command 'titled', method take", "Titled", "title", "CARD");
    }

    @Test
    void aSummaryOnAQuestionsFormFails() {
        assertFails(new SummedCommand(), "Command 'summed', method take", "Summed", "summary", "CARD");
    }

    @Test
    void valuesOnAQuestionsFormFail() {
        assertFails(new ValuedCommand(), "Command 'valued', method take", "Valued", "values", "CARD");
    }

    @Test
    void aDefaultOnAQuestionsFormFails() {
        assertFails(new DefaultedCommand(), "Command 'defaulted', method take", "Defaulted", "title", "@Default");
    }

    @Test
    void aShowWhenOnAQuestionsFormFails() {
        assertFails(new ShownCommand(), "Command 'shown', method take", "Shown", "title", "@ShowWhen");
    }

    @Test
    void aGroupOnAQuestionsFormFails() {
        assertFails(new GroupedCommand(), "Command 'grouped', method take", "Grouped", "parcel", "@Group");
    }

    @Test
    void aDefaultOnAPlainRecordFails() {
        assertFails(new PlainCommand(), "Command 'plain', method take", "Plain", "title", "@Default");
    }

    @Test
    void aRecordComponentOfAQuestionsFormStillFails() {
        assertFails(new NestedCommand(), "Command 'nested', method take", "parcel", "not expanded");
    }

    @Test
    void aCardBesideAnotherFormFails() {
        assertFails(new TwoFormsCommand(), "Command 'twoforms', method take", "Task", "Questions", "one form");
    }

    @Test
    void aDefaultWithAValueAndAProviderFails() {
        assertFails(new BothCommand(), "Command 'both', method take", "Both", "title", "value", "provider");
    }

    @Test
    void aDefaultWithTwoValuesFails() {
        assertFails(new TwoValuesCommand(), "Command 'twovalues', method take", "TwoValues", "title", "one value");
    }

    @Test
    void aDefaultOnAGroupFails() {
        assertFails(new DefaultGroupCommand(), "Command 'defaultgroup', method take", "DefaultGroup", "when",
            "@Default", "group");
    }

    @Test
    void aGroupOnAFieldFails() {
        assertFails(new GroupFieldCommand(), "Command 'groupfield', method take", "GroupField", "title", "@Group",
            "record");
    }

    @Test
    void aCardFieldWithAScreenRendererFails() {
        assertFails(new ScreenCommand(), "Command 'screen', method take", "the form field 'title'", "Screened",
            "ScreenParameterRenderer");
    }

    @Test
    void aMissingConditionBeanFailsStartup() {
        assertFails(new MissingCommand(), "Command 'missing', method take", "Missing", "title", "Never", "bean");
    }

    @Test
    void offlineChecksDoNotLookUpTheBeans() {
        assertThatCode(() -> new CommandsDispatcher(new MissingCommand(), context, false)).doesNotThrowAnyException();
    }

    @Test
    void aShowWhenOnAPrimitiveFails() {
        assertFails(new PrimitiveShownCommand(), "Command 'primitiveshown', method take", "PrimitiveShown", "count",
            "@ShowWhen", "primitive");
    }

    private void assertFails(Object command, String... fragments) {
        assertThatThrownBy(() -> new CommandsDispatcher(command, context))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContainingAll(fragments);
    }

    @BotCommand(value = "card", description = "Card")
    public static class CardCommand {
        @CommandMethod(arguments = "{title}&{when.date}&{when.time}&{reward.amount}")
        public void take(Task task) {
        }
    }

    @BotCommand(value = "titled", description = "Titled")
    public static class TitledCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Titled form) {
        }
    }

    @BotCommand(value = "summed", description = "Summed")
    public static class SummedCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Summed form) {
        }
    }

    @BotCommand(value = "valued", description = "Valued")
    public static class ValuedCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Valued form) {
        }
    }

    @BotCommand(value = "defaulted", description = "Defaulted")
    public static class DefaultedCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Defaulted form) {
        }
    }

    @BotCommand(value = "shown", description = "Shown")
    public static class ShownCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Shown form) {
        }
    }

    @BotCommand(value = "grouped", description = "Grouped")
    public static class GroupedCommand {
        @CommandMethod(arguments = "{title}&{parcel}")
        public void take(Grouped form) {
        }
    }

    @BotCommand(value = "plain", description = "Plain")
    public static class PlainCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Plain plain) {
        }
    }

    @BotCommand(value = "nested", description = "Nested")
    public static class NestedCommand {
        @CommandMethod(arguments = "{title}&{parcel}")
        public void take(Nested form) {
        }
    }

    @BotCommand(value = "twoforms", description = "Two forms")
    public static class TwoFormsCommand {
        @CommandMethod(arguments = "{title}&{when.date}&{when.time}&{reward.amount}&{question}")
        public void take(Task task, Questions questions) {
        }
    }

    @BotCommand(value = "both", description = "Both")
    public static class BothCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Both form) {
        }
    }

    @BotCommand(value = "twovalues", description = "Two values")
    public static class TwoValuesCommand {
        @CommandMethod(arguments = "{title}")
        public void take(TwoValues form) {
        }
    }

    @BotCommand(value = "defaultgroup", description = "Default group")
    public static class DefaultGroupCommand {
        @CommandMethod(arguments = "{when.date}&{when.time}")
        public void take(DefaultGroup form) {
        }
    }

    @BotCommand(value = "groupfield", description = "Group field")
    public static class GroupFieldCommand {
        @CommandMethod(arguments = "{title}")
        public void take(GroupField form) {
        }
    }

    @BotCommand(value = "screen", description = "Screen")
    public static class ScreenCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Screened form) {
        }
    }

    @BotCommand(value = "primitiveshown", description = "Primitive shown")
    public static class PrimitiveShownCommand {
        @CommandMethod(arguments = "{title}&{count}")
        public void take(PrimitiveShown form) {
        }
    }

    @BotCommand(value = "missing", description = "Missing")
    public static class MissingCommand {
        @CommandMethod(arguments = "{title}")
        public void take(Missing form) {
        }
    }

    @Form(layout = Form.Layout.CARD, title = "Task", summary = Line.class, values = TaskValues.class)
    public record Task(@Default(provider = Today.class) String title, @Group(values = WhenValues.class) When when,
                       @ShowWhen(Always.class) Reward reward) {
    }

    public record When(@Default("2026-12-25") LocalDate date, @Parameter(required = false) String time) {
    }

    public record Reward(@Parameter(required = false) Integer amount) {
    }

    public record Parcel(String code) {
    }

    @Form(title = "Titled")
    public record Titled(String title) {
    }

    @Form(summary = Line.class)
    public record Summed(String title) {
    }

    @Form(values = TaskValues.class)
    public record Valued(String title) {
    }

    @Form
    public record Defaulted(@Default("x") String title) {
    }

    @Form(layout = Form.Layout.CARD)
    public record PrimitiveShown(String title, @ShowWhen(Always.class) @Default("0") int count) {
    }

    @Form
    public record Shown(@ShowWhen(Always.class) String title) {
    }

    @Form
    public record Grouped(String title, @Group @Parameter("parcel") Parcel parcel) {
    }

    public record Plain(@Default("x") String title) {
    }

    @Form
    public record Nested(String title, Parcel parcel) {
    }

    @Form
    public record Questions(String question) {
    }

    @Form(layout = Form.Layout.CARD)
    public record Both(@Default(value = "x", provider = Today.class) String title) {
    }

    @Form(layout = Form.Layout.CARD)
    public record TwoValues(@Default({"x", "y"}) String title) {
    }

    @Form(layout = Form.Layout.CARD)
    public record DefaultGroup(@Default("x") When when) {
    }

    @Form(layout = Form.Layout.CARD)
    public record GroupField(@Group String title) {
    }

    @Form(layout = Form.Layout.CARD)
    public record Screened(@Parameter(rendering = @Rendering(type = Pictured.class)) String title) {
    }

    @Form(layout = Form.Layout.CARD)
    public record Missing(@ShowWhen(Never.class) String title) {
    }

    public static class Always implements FormCondition {
        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(true);
        }
    }

    public static class Never implements FormCondition {
        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(false);
        }
    }

    public static class Today implements FormValue {
        @Override
        public Mono<String> value(FormContext form) {
            return Mono.just("today");
        }
    }

    public static class WhenValues implements FormValues<When> {
        @Override
        public Mono<When> values(FormContext form) {
            return Mono.empty();
        }
    }

    public static class TaskValues implements FormValues<Task> {
        @Override
        public Mono<Task> values(FormContext form) {
            return Mono.empty();
        }
    }

    public static class Line implements FormSummary {
        @Override
        public Mono<Text> summary(FormContext form) {
            return Mono.just(Text.of("line"));
        }
    }

    public static class Pictured implements ScreenParameterRenderer {
        @Override
        public Mono<Response> render(ParameterRequest request) {
            return Mono.empty();
        }
    }
}
