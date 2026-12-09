package io.github.baevkir.sessionbot.screen;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaTest {

    @Test
    void bytesAreComparedByContent() {
        assertThat(Media.bytes("chart.png", new byte[] {1, 2}))
            .isEqualTo(Media.bytes("chart.png", new byte[] {1, 2}))
            .hasSameHashCodeAs(Media.bytes("chart.png", new byte[] {1, 2}))
            .isNotEqualTo(Media.bytes("chart.png", new byte[] {1, 3}))
            .isNotEqualTo(Media.bytes("other.png", new byte[] {1, 2}));
    }

    @Test
    void bytesAreCopiedInAndOut() {
        var given = new byte[] {1, 2};
        var media = (Media.Bytes) Media.bytes("chart.png", given);

        given[0] = 9;
        media.bytes()[1] = 9;

        assertThat(media.bytes()).containsExactly(1, 2);
    }

    @Test
    void bytesShowTheirNameAndLengthOnly() {
        assertThat(Media.bytes("chart.png", new byte[] {1, 2, 3})).hasToString("Bytes[name=chart.png, length=3]");
    }

    @Test
    void idsAndUrlsAreValues() {
        assertThat(Media.id("file")).isEqualTo(Media.id("file")).isNotEqualTo(Media.url("file"));
        assertThat(Media.url("https://example.org/a.png")).isEqualTo(Media.url("https://example.org/a.png"));
    }

    @Test
    void nullsAreRefused() {
        assertThatThrownBy(() -> Media.id(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Media.url(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Media.bytes(null, new byte[] {1})).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Media.bytes("a.png", null)).isInstanceOf(NullPointerException.class);
    }
}
