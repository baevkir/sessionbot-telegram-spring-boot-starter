package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResponseTest {

    private final Screen screen = Screen.of(Text.of("x"));

    @Test
    void thenAppendsTheSteps() {
        assertThat(Response.onCard(screen).toast("Saved").then(Response.deleteCard()).steps())
            .containsExactly(new Response.OnCard(screen), new Response.DeleteCard());
    }

    @Test
    void ephemeralStepsCompareByScreen() {
        assertThat(Response.sendEphemeral(screen)).isEqualTo(Response.sendEphemeral(screen));
        assertThat(Response.sendEphemeral(screen).steps()).containsExactly(new Response.SendEphemeral(screen));
        assertThat(Response.onCardEphemeral(screen).steps()).containsExactly(new Response.OnCardEphemeral(screen));
    }

    @Test
    void thenKeepsTheFirstAnswer() {
        assertThat(Response.onCard(screen).toast("a").then(Response.empty().alert("b")).answer())
            .contains(new Response.Answer("a", false));
        assertThat(Response.onCard(screen).then(Response.empty().alert("b")).answer())
            .contains(new Response.Answer("b", true));
    }

    @Test
    void aLaterAnswerReplaces() {
        assertThat(Response.empty().toast("a").alert("b").answer()).contains(new Response.Answer("b", true));
    }

    @Test
    void everyStep() {
        var ids = new ArrayList<>(List.of(1, 2));
        var response = Response.send(screen).then(Response.edit(7, screen)).then(Response.delete(ids));
        ids.add(3);
        assertThat(response.steps()).containsExactly(new Response.Send(screen), new Response.Edit(7, screen),
            new Response.Delete(List.of(1, 2)));
        assertThat(Response.empty().steps()).isEmpty();
        assertThat(Response.empty().answer()).isEmpty();
    }

    @Test
    void equalityIsStructural() {
        assertThat(Response.edit(7, screen).toast("t")).isEqualTo(Response.edit(7, screen).toast("t"))
            .isNotEqualTo(Response.edit(7, screen));
    }

    @Test
    void aResponseIsImmutable() {
        var base = Response.send(screen);
        base.toast("x");
        base.then(Response.deleteCard());
        assertThat(base).isEqualTo(Response.send(screen));
    }

    @Test
    void editOfARefIsAShowStep() {
        var ref = MessageRef.ephemeral("42", 8L, 9);

        assertThat(Response.edit(ref, screen).steps()).containsExactly(new Response.Show(ref, screen));
    }

    @Test
    void deleteOfRefsIsARemoveStep() {
        var first = MessageRef.chat("42", 5);
        var second = MessageRef.inline("inl-1");

        assertThat(Response.delete(first, second).steps()).containsExactly(new Response.Remove(List.of(first, second)));
    }

    @Test
    void startKeepsItsCommandAndAnswers() {
        var answers = new HashMap<>(Map.of("title", "Milk"));
        var response = Response.send(screen).then(Response.start("add", answers));
        answers.put("title", "Bread");

        assertThat(response.steps())
            .containsExactly(new Response.Send(screen), new Response.Start("add", Map.of("title", "Milk")));
    }

    @Test
    void aRemoveStepRefusesANullRef() {
        assertThatThrownBy(() -> Response.delete(MessageRef.chat("42", 5), null))
            .isInstanceOf(NullPointerException.class);
    }
}
