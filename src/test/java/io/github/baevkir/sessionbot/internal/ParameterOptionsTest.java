package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.annotation.RenderingOption;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.fixtures.PlanOptions;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import org.springframework.context.support.GenericApplicationContext;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParameterOptionsTest {

    private final CommandContext context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/choices"));

    private GenericApplicationContext applicationContext;

    @BeforeEach
    void setUp() {
        applicationContext = new GenericApplicationContext();
        applicationContext.registerBean(PlanOptions.class);
        applicationContext.refresh();
    }

    @AfterEach
    void tearDown() {
        applicationContext.close();
    }

    @DisplayName("the annotation's options are the options")
    @Test
    void annotationOptionsAreTheOptions() {
        var choices = new Choices();

        StepVerifier.create(optionsOf(choices).of(parameter(choices, "size&{size}"), context))
            .expectNext(List.of(new ParameterOption("s", "Small"), new ParameterOption("m", "Medium")))
            .verifyComplete();
    }

    @DisplayName("an enum offers its constants: the value is the name, the label its toString(), and only they are accepted")
    @Test
    void anEnumOffersItsConstants() {
        var choices = new Choices();
        var shade = parameter(choices, "shade&{shade}");

        StepVerifier.create(optionsOf(choices).of(shade, context))
            .expectNext(List.of(new ParameterOption("DARK", "dark"), new ParameterOption("LIGHT", "light")))
            .verifyComplete();
        assertThat(optionsOf(choices).restricted(shade)).isTrue();
    }

    @DisplayName("a provider offers its options for the conversation")
    @Test
    void aProviderOffersItsOptionsForTheContext() {
        var choices = new Choices();

        StepVerifier.create(optionsOf(choices).of(parameter(choices, "plan&{plan}"), context))
            .expectNext(List.of(new ParameterOption("p1", "Plan 1"), new ParameterOption("p2", "Plan 2")))
            .verifyComplete();
    }

    @DisplayName("onlyOptions restricts a parameter, plain options do not")
    @Test
    void onlyOptionsRestrictsAndPlainOptionsDoNot() {
        var choices = new Choices();
        var options = optionsOf(choices);

        assertThat(options.restricted(parameter(choices, "strict&{size}"))).isTrue();
        assertThat(options.restricted(parameter(choices, "size&{size}"))).isFalse();
        assertThat(options.restricted(parameter(choices, "plan&{plan}"))).isFalse();
    }

    @DisplayName("both options and a provider fail startup")
    @Test
    void bothOptionsAndAProviderFailStartup() {
        assertThatThrownBy(() -> optionsOf(new BothSources()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("'choice'");
    }

    @DisplayName("onlyOptions without options fails startup")
    @Test
    void onlyOptionsWithoutOptionsFailsStartup() {
        assertThatThrownBy(() -> optionsOf(new OnlyOptionsWithoutOptions()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("'choice'");
    }

    @DisplayName("a provider without a bean fails startup")
    @Test
    void aProviderWithoutABeanFailsStartup() {
        assertThatThrownBy(() -> optionsOf(new ProviderWithoutBean()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("'choice'");
    }

    private ParameterOptions optionsOf(Object command) {
        return new ParameterOptions("choices", MethodMatcher.create(command).getMethods(), applicationContext);
    }

    private static ParameterDescriptor parameter(Object command, String template) {
        return MethodMatcher.create(command).getMethods().stream()
            .filter(method -> method.getArguments().equals(template))
            .findFirst()
            .orElseThrow()
            .getParameters()
            .getFirst();
    }

    static class Choices {

        @CommandMethod(arguments = "size&{size}")
        public void size(@Parameter(value = "size", rendering = @Rendering(options = {
            @RenderingOption(value = "s", displayValue = "Small"),
            @RenderingOption(value = "m", displayValue = "Medium")})) String size) {
        }

        @CommandMethod(arguments = "strict&{size}")
        public void strict(@Parameter(value = "size",
            rendering = @Rendering(options = {@RenderingOption("s")}, onlyOptions = true)) String size) {
        }

        @CommandMethod(arguments = "shade&{shade}")
        public void shade(@Parameter("shade") Shade shade) {
        }

        @CommandMethod(arguments = "plan&{plan}")
        public void plan(@Parameter(value = "plan", rendering = @Rendering(optionsProvider = PlanOptions.class)) String plan) {
        }
    }

    static class BothSources {

        @CommandMethod(arguments = "pick&{choice}")
        public void pick(@Parameter(value = "choice", rendering = @Rendering(options = {@RenderingOption("a")},
            optionsProvider = PlanOptions.class)) String choice) {
        }
    }

    static class OnlyOptionsWithoutOptions {

        @CommandMethod(arguments = "pick&{choice}")
        public void pick(@Parameter(value = "choice", rendering = @Rendering(onlyOptions = true)) String choice) {
        }
    }

    static class ProviderWithoutBean {

        @CommandMethod(arguments = "pick&{choice}")
        public void pick(@Parameter(value = "choice", rendering = @Rendering(optionsProvider = MissingOptions.class)) String choice) {
        }
    }

    static class MissingOptions implements OptionsProvider {

        @Override
        public Publisher<ParameterOption> options(CommandContext context) {
            return Flux.empty();
        }
    }

    enum Shade {
        DARK, LIGHT;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
