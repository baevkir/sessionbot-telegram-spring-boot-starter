package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseTest {

    private final Screen screen = Screen.of(Text.of("x"));

    @Test
    void thenAppendsTheSteps() {
        assertThat(Response.onCard(screen).toast("Saved").then(Response.deleteCard()).steps())
            .containsExactly(new Response.OnCard(screen), new Response.DeleteCard());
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
}
