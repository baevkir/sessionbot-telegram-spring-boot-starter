package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.Default;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.Group;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.form.FormCondition;
import io.github.baevkir.sessionbot.form.FormContext;
import io.github.baevkir.sessionbot.form.FormValues;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardFormTest {

    private static final LocalDate CHRISTMAS = LocalDate.of(2026, 12, 25);

    @Test
    void fieldsFlattenDepthFirstNamedByPath() {
        assertThat(CardForm.of(Task.class).fields()).extracting(ParameterDescriptor::getName)
            .containsExactly("title", "when.date", "when.time", "reward.amount");
    }

    @Test
    void aNestedFieldKeepsItsDisplayName() {
        assertThat(CardForm.of(Task.class).fields()).extracting(ParameterDescriptor::getDisplayName)
            .containsExactly("title", "date", "At", "amount");
    }

    @Test
    void constructBuildsTheNestedRecords() {
        assertThat(CardForm.of(Task.class).construct(List.of("Milk", CHRISTMAS, LocalTime.NOON, 10), Set.of()))
            .isEqualTo(new Task("Milk", new When(CHRISTMAS, LocalTime.NOON), new Reward(10)));
    }

    @Test
    void aHiddenGroupIsNull() {
        var built = (Task) CardForm.of(Task.class).construct(Arrays.asList("Milk", null, null, 10), Set.of("when"));

        assertThat(built.when()).isNull();
        assertThat(built.reward()).isEqualTo(new Reward(10));
    }

    @Test
    void aHiddenFieldIsNull() {
        var built = (Task) CardForm.of(Task.class)
            .construct(Arrays.asList("Milk", CHRISTMAS, LocalTime.NOON, 10), Set.of("when.time"));

        assertThat(built.when()).isEqualTo(new When(CHRISTMAS, null));
    }

    @Test
    void membersKeepTheGroupsRules() {
        var members = CardForm.of(Task.class).members();

        assertThat(members).extracting(CardForm.Member::path).containsExactly("title", "when", "reward");
        assertThat(((CardForm.Section) members.get(1)).values()).contains(WhenValues.class);
        assertThat(((CardForm.Section) members.get(1)).members()).extracting(CardForm.Member::path)
            .containsExactly("when.date", "when.time");
        assertThat(members.get(2).showWhen()).contains(Always.class);
    }

    @Test
    void aFieldKeepsItsDefault() {
        var title = (CardForm.Field) CardForm.of(Task.class).members().getFirst();

        assertThat(title.preset()).map(Default::value)
            .hasValueSatisfying(value -> assertThat(value).containsExactly("Milk"));
    }

    @Test
    void aRecordComponentWithParameterIsOneField() {
        assertThat(CardForm.of(Labelled.class).fields()).extracting(ParameterDescriptor::getName)
            .containsExactly("title", "parcel");
    }

    @Test
    void theConstructorsRefusalIsRethrownAsItIs() {
        assertThatThrownBy(() -> CardForm.of(Checked.class).construct(List.of(""), Set.of()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("empty");
    }

    @Test
    void aCardParameterRecordTakesTheCardsFields() {
        var parameterRecord = ParameterRecord.of(Task.class);

        assertThat(parameterRecord.card()).isPresent();
        assertThat(parameterRecord.components()).extracting(ParameterDescriptor::getName)
            .containsExactly("title", "when.date", "when.time", "reward.amount");
        assertThat(parameterRecord.construct(List.of("Milk", CHRISTMAS, LocalTime.NOON, 10)))
            .isEqualTo(new Task("Milk", new When(CHRISTMAS, LocalTime.NOON), new Reward(10)));
    }

    @Test
    void aQuestionsFormHasNoCard() {
        assertThat(ParameterRecord.of(Questions.class).card()).isEmpty();
    }

    @Form(layout = Form.Layout.CARD)
    record Task(@Default("Milk") String title, @Group(values = WhenValues.class) When when,
                @ShowWhen(Always.class) Reward reward) {
    }

    record When(LocalDate date, @Parameter(displayName = "At", required = false) LocalTime time) {
    }

    record Reward(Integer amount) {
    }

    record Parcel(String code) {
    }

    @Form(layout = Form.Layout.CARD)
    record Labelled(String title, @Parameter("parcel") Parcel parcel) {
    }

    @Form(layout = Form.Layout.CARD)
    record Checked(String title) {
        Checked {
            if (title.isEmpty()) {
                throw new IllegalArgumentException("empty");
            }
        }
    }

    @Form
    record Questions(String title) {
    }

    static class WhenValues implements FormValues<When> {
        @Override
        public Mono<When> values(FormContext form) {
            return Mono.empty();
        }
    }

    static class Always implements FormCondition {
        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(true);
        }
    }
}
