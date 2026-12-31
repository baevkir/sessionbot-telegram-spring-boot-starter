package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CommandFallback;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.fixtures.TrainingCommands.Plan;
import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.guard.Guarded;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import reactor.core.publisher.Mono;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SuppressWarnings("removal")
class OnCommandChecksTest {
    private static final String CHARACTERS_64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.registerBean(AllowGuard.class, AllowGuard::new);
        context.registerBean(OtherGuard.class, OtherGuard::new);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void anEmptyNameFails() {
        assertFails(new EmptyName(), "", "EmptyName.nameless", "empty");
    }

    @Test
    void aNameWithAReservedCharacterFails() {
        assertFails(new ReservedName(), "a?b", "ReservedName.asking (@OnCommand /a?b)", "/@?&#:%");
    }

    @Test
    void aVisibleNameTheMenuRefusesFails() {
        assertFails(new CapitalName(), "Train", "CapitalName.train", "1 to 32 lowercase");
    }

    @Test
    void aHiddenNameNeedNotFitTheMenu() {
        assertThat(command(new HiddenCapitalName(), "Train").getCommandIdentifier()).isEqualTo("Train");
    }

    @Test
    void twoMethodsWithOneParameterCountFail() {
        assertFails(new SameCount(), "pick", "SameCount.first", "SameCount.second", "number of @Parameters");
    }

    @Test
    void aRecordCountsItsComponents() {
        assertFails(new RecordAndTwo(), "plan", "RecordAndTwo.plan", "2 @Parameter(s)", "number of @Parameters");
    }

    @Test
    void twoParametersOfOneNameFail() {
        assertFails(new TwoParametersOneName(), "plan", "TwoParametersOneName.plan (@OnCommand /plan)",
            "two @Parameters named 'code'");
    }

    @Test
    void methodsDisagreeingOnHiddenFail() {
        assertFails(new HiddenOnOne(), "list", "HiddenOnOne", "hidden");
    }

    @Test
    void methodsDisagreeingOnEphemeralFail() {
        assertFails(new EphemeralOnOne(), "list", "EphemeralOnOne", "ephemeral");
    }

    @Test
    void methodsDisagreeingOnGuardsFail() {
        assertFails(new DisagreeingGuards(), "x", "DisagreeingGuards.", "(@OnCommand /x)", "its guards differ from",
            "give every method of the command the same @Guarded");
    }

    @Test
    void theSameGuardsInAnotherOrderAreAllowed() {
        assertThat(command(new ReorderedGuards(), "x").guards())
            .containsExactlyInAnyOrder(context.getBean(AllowGuard.class), context.getBean(OtherGuard.class));
    }

    @Test
    void twoDescriptionsFail() {
        assertFails(new TwoDescriptions(), "list", "Your lists", "All lists");
    }

    @Test
    void twoButtonsFail() {
        assertFails(new TwoButtons(), "list", "TwoButtons", "two buttons", "'Lists'", "'All'");
    }

    @Test
    void aButtonOnOneMethodIsTheCommands() {
        assertThat(command(new ButtonOnOne(), "list").button()).isEqualTo("Lists");
    }

    @Test
    void aHiddenCommandWithAButtonFails() {
        assertFails(new HiddenButton(), "list", "HiddenButton", "a hidden command gets no button");
    }

    @Test
    void theSameDescriptionTwiceIsAllowed() {
        assertThat(command(new SameDescriptionTwice(), "list").getDescription(null)).isEqualTo("Your lists");
    }

    @Test
    void aDescriptionOnOneMethodIsEnough() {
        assertThat(command(new DescriptionOnOne(), "list").getDescription(null)).isEqualTo("Your lists");
    }

    @Test
    void aVisibleCommandWithoutADescriptionFails() {
        assertFails(new NoDescription(), "list", "NoDescription.list (@OnCommand /list)", "needs a description",
            "hidden = true");
    }

    @Test
    void aDescriptionOverTheMenuLimitFails() {
        assertFails(new LongDescription(), "list", "LongDescription.list (@OnCommand /list)", "257 characters",
            "at most 256");
    }

    @Test
    void aMethodThatIsAlsoACommandMethodFails() {
        assertFails(new AlsoCommandMethod(), "list", "AlsoCommandMethod.list", "@CommandMethod");
    }

    @Test
    void aMethodThatIsAlsoACommandFallbackFails() {
        assertFails(new AlsoFallback(), "list", "AlsoFallback.list", "@CommandFallback");
    }

    @Test
    void aMethodThatIsAlsoAnOnCallbackFails() {
        assertFails(new AlsoOnCallback(), "list", "AlsoOnCallback.list", "@OnCallback");
    }

    @Test
    void aMethodTakingAnActionRecordFails() {
        assertFails(new TakesAction(), "list", "TakesAction.list", "OpenBoard", "@OnCallback");
    }

    @Test
    void anOptionsMistakeFailsAsForACommandMethod() {
        assertFails(new OnlyOptionsWithoutOptions(), "pick", "'choice'");
    }

    @Test
    void aTemplateWithoutAParametersPlaceholderFails() {
        assertFails(new UnplacedParameter(), "x", "buy", "{product}");
    }

    @Test
    void aRecordWhoseComponentsTheTemplateLacksFails() {
        assertFails(new UnplacedRecord(), "x", "deliver", "{street}");
    }

    @Test
    void twoTemplatesThatTieFail() {
        assertFails(new TiedTemplates(), "x", "equally");
    }

    @Test
    void theSameTemplateTwiceFails() {
        assertFails(new SameTemplate(), "x", "both have the template 'buy&{product}'");
    }

    @Test
    void templatedMethodsMayShareAParameterCount() {
        assertThat(command(new SharedCount(), "x").getCommandIdentifier()).isEqualTo("x");
    }

    private MethodCommand command(Object bean, String name) {
        var methods = Arrays.stream(bean.getClass().getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals(name))
            .toList();
        return new MethodCommand(bean, name, methods, context, true);
    }

    private void assertFails(Object bean, String name, String... fragments) {
        assertThatThrownBy(() -> command(bean, name))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContainingAll(fragments);
    }

    public static class LongDescription {
        @OnCommand(value = "list", description = CHARACTERS_64 + CHARACTERS_64 + CHARACTERS_64 + CHARACTERS_64 + "!")
        public void list() {
        }
    }

    public static class EmptyName {
        @OnCommand(value = "", description = "Nameless")
        public void nameless() {
        }
    }

    public static class ReservedName {
        @OnCommand(value = "a?b", description = "Asks")
        public void asking() {
        }
    }

    public static class CapitalName {
        @OnCommand(value = "Train", description = "Trains")
        public void train() {
        }
    }

    public static class HiddenCapitalName {
        @OnCommand(value = "Train", hidden = true)
        public void train() {
        }
    }

    public static class SameCount {
        @OnCommand(value = "pick", description = "Pick")
        public void first(@Parameter("first") String first) {
        }

        @OnCommand("pick")
        public void second(@Parameter("second") String second) {
        }
    }

    public static class RecordAndTwo {
        @OnCommand(value = "plan", description = "Plan")
        public void plan(Plan plan) {
        }

        @OnCommand("plan")
        public void plan(@Parameter("goal") String goal, @Parameter("level") String level) {
        }
    }

    public static class TwoParametersOneName {
        @OnCommand(value = "plan", description = "Plan")
        public void plan(@Parameter("code") String first, @Parameter("code") String second) {
        }
    }

    public static class HiddenOnOne {
        @OnCommand(value = "list", description = "Your lists")
        public void list() {
        }

        @OnCommand(value = "list", hidden = true)
        public void list(@Parameter("name") String name) {
        }
    }

    public static class EphemeralOnOne {
        @OnCommand(value = "list", description = "Your lists")
        public void list() {
        }

        @OnCommand(value = "list", ephemeral = true)
        public void list(@Parameter("name") String name) {
        }
    }

    public static class DisagreeingGuards {
        @OnCommand(value = "x", description = "X")
        @Guarded(AllowGuard.class)
        public void first() {
        }

        @OnCommand("x")
        public void second(@Parameter("name") String name) {
        }
    }

    public static class ReorderedGuards {
        @OnCommand(value = "x", description = "X")
        @Guarded({AllowGuard.class, OtherGuard.class})
        public void first() {
        }

        @OnCommand("x")
        @Guarded({OtherGuard.class, AllowGuard.class})
        public void second(@Parameter("name") String name) {
        }
    }

    public static class AllowGuard implements CommandGuard {
        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }

    public static class OtherGuard implements CommandGuard {
        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }

    public static class TwoDescriptions {
        @OnCommand(value = "list", description = "Your lists")
        public void list() {
        }

        @OnCommand(value = "list", description = "All lists")
        public void list(@Parameter("name") String name) {
        }
    }

    public static class TwoButtons {
        @OnCommand(value = "list", description = "Your lists", button = "Lists")
        public void list() {
        }

        @OnCommand(value = "list", button = "All")
        public void list(@Parameter("name") String name) {
        }
    }

    public static class ButtonOnOne {
        @OnCommand(value = "list", description = "Your lists", button = "Lists")
        public void list() {
        }

        @OnCommand(value = "list")
        public void list(@Parameter("name") String name) {
        }
    }

    public static class HiddenButton {
        @OnCommand(value = "list", hidden = true, button = "Lists")
        public void list() {
        }
    }

    public static class SameDescriptionTwice {
        @OnCommand(value = "list", description = "Your lists")
        public void list() {
        }

        @OnCommand(value = "list", description = "Your lists")
        public void list(@Parameter("name") String name) {
        }
    }

    public static class DescriptionOnOne {
        @OnCommand("list")
        public void list() {
        }

        @OnCommand(value = "list", description = "Your lists")
        public void list(@Parameter("name") String name) {
        }
    }

    public static class NoDescription {
        @OnCommand("list")
        public void list() {
        }
    }

    public static class AlsoCommandMethod {
        @OnCommand(value = "list", description = "Your lists")
        @CommandMethod
        public void list() {
        }
    }

    public static class AlsoFallback {
        @OnCommand(value = "list", description = "Your lists")
        @CommandFallback
        public void list() {
        }
    }

    public static class AlsoOnCallback {
        @OnCommand(value = "list", description = "Your lists")
        @OnCallback
        public void list() {
        }
    }

    public static class TakesAction {
        @OnCommand(value = "list", description = "Your lists")
        public void list(OpenBoard action) {
        }
    }

    public static class OnlyOptionsWithoutOptions {
        @OnCommand(value = "pick", description = "Pick")
        public void pick(@Parameter(value = "choice", rendering = @Rendering(onlyOptions = true)) String choice) {
        }
    }

    public record Delivery(String street, String note) {
    }

    public static class UnplacedParameter {
        @OnCommand(value = "x", description = "X", arguments = "buy")
        public void buy(@Parameter("product") String product) {
        }
    }

    public static class UnplacedRecord {
        @OnCommand(value = "x", description = "X", arguments = "deliver")
        public void deliver(Delivery delivery) {
        }
    }

    public static class TiedTemplates {
        @OnCommand(value = "x", description = "X", arguments = "x&{a}")
        public void first(@Parameter("a") String first) {
        }

        @OnCommand(value = "x", arguments = "{b}&y")
        public void second(@Parameter("b") String second) {
        }
    }

    public static class SameTemplate {
        @OnCommand(value = "x", description = "X", arguments = "buy&{product}")
        public void first(@Parameter("product") String product) {
        }

        @OnCommand(value = "x", arguments = "buy&{product}")
        public void second(@Parameter("product") String product) {
        }
    }

    public static class SharedCount {
        @OnCommand(value = "x", description = "X", arguments = "buy&{product}")
        public void buy(@Parameter("product") String product) {
        }

        @OnCommand(value = "x", arguments = "sell&{product}")
        public void sell(@Parameter("product") String product) {
        }
    }
}
