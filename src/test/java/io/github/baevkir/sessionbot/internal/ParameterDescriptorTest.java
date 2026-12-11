package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.annotation.RenderingOption;
import io.github.baevkir.sessionbot.render.ParameterOption;
import io.github.baevkir.sessionbot.fixtures.PlanOptions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ParameterDescriptorTest {

    @SuppressWarnings("unused")
    void pick(@Parameter(value = "size", rendering = @Rendering(options = {
        @RenderingOption(value = "s", displayValue = "Small"),
        @RenderingOption("m")
    })) String size) {
    }

    @SuppressWarnings("unused")
    void planned(@Parameter(value = "plan",
        rendering = @Rendering(optionsProvider = PlanOptions.class, onlyOptions = true)) String plan) {
    }

    @Test
    void optionsProviderAndOnlyOptionsAreRead() throws Exception {
        var planned = ParameterDescriptor.handleParameter(
            getClass().getDeclaredMethod("planned", String.class).getParameters()[0]).build();
        var picked = ParameterDescriptor.handleParameter(
            getClass().getDeclaredMethod("pick", String.class).getParameters()[0]).build();

        assertThat(planned.getOptionsProvider()).isEqualTo(PlanOptions.class);
        assertThat(planned.isOnlyOptions()).isTrue();
        assertThat(picked.getOptionsProvider()).isNull();
        assertThat(picked.isOnlyOptions()).isFalse();
    }

    @Test
    void renderingOptionsBecomeParameterOptionsWithLabelsDefaultingToTheValue() throws Exception {
        var parameter = getClass().getDeclaredMethod("pick", String.class).getParameters()[0];

        var descriptor = ParameterDescriptor.handleParameter(parameter).build();

        assertThat(descriptor.getOptions()).containsExactly(
            new ParameterOption("s", "Small"),
            new ParameterOption("m", "m"));
    }

    @Test
    void aComponentWithoutAnnotationIsARequiredAnswerNamedAfterIt() {
        var descriptor = ParameterDescriptor.ofComponent(Plain.class.getRecordComponents()[0]);

        assertThat(descriptor.isAnnotated()).isTrue();
        assertThat(descriptor.getName()).isEqualTo("title");
        assertThat(descriptor.getDisplayName()).isEqualTo("title");
        assertThat(descriptor.isRequired()).isTrue();
        assertThat(descriptor.getRenderer()).isEqualTo("defaultParameterRenderer");
        assertThat(descriptor.getParameterType()).isEqualTo(String.class);
    }

    @Test
    void aComponentAnnotationIsRead() {
        var descriptor = ParameterDescriptor.ofComponent(Annotated.class.getRecordComponents()[0]);

        assertThat(descriptor.getName()).isEqualTo("who");
        assertThat(descriptor.getDisplayName()).isEqualTo("Assignee");
        assertThat(descriptor.isRequired()).isFalse();
        assertThat(descriptor.isOnlyOptions()).isTrue();
        assertThat(descriptor.getOptions()).containsExactly(new ParameterOption("me", "me"));
    }

    @Test
    void aComponentAnnotationSurvivesAnExplicitConstructor() {
        var descriptor = ParameterDescriptor.ofComponent(Explicit.class.getRecordComponents()[0]);

        assertThat(descriptor.getName()).isEqualTo("code");
    }

    record Plain(String title) {
    }

    record Annotated(@Parameter(value = "who", displayName = "Assignee", required = false,
        rendering = @Rendering(options = @RenderingOption("me"), onlyOptions = true)) String assignee) {
    }

    record Explicit(@Parameter("code") String value) {
        Explicit(String value) {
            this.value = value.trim();
        }
    }
}
