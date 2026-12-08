package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.internal.ActionType;
import io.github.baevkir.sessionbot.internal.MessageDescriptor;
import io.github.baevkir.sessionbot.screen.Button;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class CallbackActionsTest {

    @DisplayName("a text that fits is kept whole")
    @Test
    void aTextThatFitsIsKeptWhole() {
        Invite whole = CallbackActions.fit(name -> new Invite(42, name), "Олег");
        Invite empty = CallbackActions.fit(name -> new Invite(42, name), "");

        assertThat(whole).isEqualTo(new Invite(42, "Олег"));
        assertThat(empty).isEqualTo(new Invite(42, ""));
    }

    @DisplayName("a long text is cut to the 64 bytes the rest of the action leaves")
    @Test
    void aLongTextIsCutToTheLimit() {
        var fitted = CallbackActions.fit(name -> new Invite(42, name), "a".repeat(100));

        assertThat(fitted).isEqualTo(new Invite(42, "a".repeat(56)));
        assertThat(bytes(fitted)).isEqualTo(64);
    }

    @DisplayName("an escaped character counts as it travels, and the search logs nothing")
    @Test
    void anEscapedCharacterCountsAsItTravels(CapturedOutput output) {
        var fitted = CallbackActions.fit(name -> new Invite(42, name), "%".repeat(40));

        assertThat(fitted).isEqualTo(new Invite(42, "%".repeat(18)));
        assertThat(bytes(fitted)).isEqualTo(62);
        assertThat(ActionType.of(Invite.class).decode(answers(fitted))).contains(fitted);
        assertThat(output).doesNotContain("exceeding");
    }

    @DisplayName("a leading ~ and a null marker are measured with their escape")
    @Test
    void theStringEscapeIsMeasured() {
        var tilde = CallbackActions.fit(name -> new Invite(42, name), "~" + "a".repeat(100));
        assertThat(tilde).isEqualTo(new Invite(42, "~" + "a".repeat(54)));
        assertThat(bytes(tilde)).isEqualTo(64);

        Padded nullMarker = CallbackActions.fit(name -> new Padded("p".repeat(56), name), "nullify");
        assertThat(nullMarker).isEqualTo(new Padded("p".repeat(56), "nul"));
    }

    @DisplayName("a multi-byte character is not split")
    @Test
    void aMultiByteCharacterIsNotSplit() {
        Invite cyrillic = CallbackActions.fit(name -> new Invite(421, name), "Я".repeat(40));
        Invite emoji = CallbackActions.fit(name -> new Invite(421, name), "😀".repeat(20));

        assertThat(cyrillic).isEqualTo(new Invite(421, "Я".repeat(27)));
        assertThat(emoji).isEqualTo(new Invite(421, "😀".repeat(13)));
    }

    @DisplayName("a flag, a joined emoji or an accented letter stays whole")
    @Test
    void aCharacterOfSeveralCodePointsStaysWhole() {
        assertThat(CallbackActions.fit(Family::new, "🇺🇦".repeat(10))).isEqualTo(new Family("🇺🇦".repeat(7)));
        assertThat(CallbackActions.fit(Family::new, "👨‍👩‍👧".repeat(5))).isEqualTo(new Family("👨‍👩‍👧".repeat(3)));
        assertThat(CallbackActions.fit(Family::new, "e\u0301".repeat(30))).isEqualTo(new Family("e\u0301".repeat(20)));
    }

    @DisplayName("an action over 64 bytes even without the text fails")
    @Test
    void anActionTooLongWithoutTheTextFails() {
        assertThatThrownBy(() -> CallbackActions.fit(name -> new Padded("p".repeat(70), name), "x"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Padded");
    }

    @DisplayName("what is not a @CallbackAction record fails")
    @Test
    void notAnActionFails() {
        assertThatThrownBy(() -> CallbackActions.fit(name -> name, "x"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("String");
    }

    @DisplayName("the action function and the text are required")
    @Test
    void theArgumentsAreRequired() {
        assertThatThrownBy(() -> CallbackActions.fit(null, "x")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CallbackActions.fit(Family::new, null)).isInstanceOf(NullPointerException.class);
    }

    private static int bytes(Object action) {
        return callbackData(action).getBytes(StandardCharsets.UTF_8).length;
    }

    private static List<String> answers(Object action) {
        return MessageDescriptor.parse(callbackData(action)).getAnswers();
    }

    private static String callbackData(Object action) {
        return Button.of("label", action).callbackData().orElseThrow();
    }

    @CallbackAction("inv")
    record Invite(long id, String name) {
    }

    @CallbackAction("f")
    record Family(String name) {
    }

    @CallbackAction("k")
    record Padded(String padding, String name) {
    }
}
