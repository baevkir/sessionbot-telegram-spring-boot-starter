package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Media;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.util.Locale;

import static io.github.baevkir.sessionbot.text.Text.bold;
import static io.github.baevkir.sessionbot.text.Text.t;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScreenRendererTest {

    private final ScreenRenderer renderer = renderer(Locale.ENGLISH);

    @Test
    void rendersHtmlAndTheKeyboard() {
        var screen = Screen.of(bold("a<b")).row(Button.of("Open", new OpenBoard(1)), Button.url("Site", "https://e.com"));

        var rendered = renderer.render(screen, null);

        assertThat(rendered.html()).isEqualTo("<b>a&lt;b</b>");
        var rows = rendered.keyboard().getKeyboard();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getFirst().getText()).isEqualTo("Open");
        assertThat(rows.getFirst().getFirst().getCallbackData()).isEqualTo("/sb?1");
        assertThat(rows.getFirst().getLast().getText()).isEqualTo("Site");
        assertThat(rows.getFirst().getLast().getUrl()).isEqualTo("https://e.com");
    }

    @Test
    void aSilentScreenRendersSilent() {
        assertThat(renderer.render(Screen.of(Text.of("x")).silent(), null).silent()).isTrue();
        assertThat(renderer.render(Screen.of(Text.of("x")), null).silent()).isFalse();
    }

    @Test
    void labelsResolveInTheViewersLocale() {
        var screen = Screen.of(t("consumer.card", "A&B", 3)).row(Button.data("{button.close:Close}", "/x"), Button.close());

        var rendered = renderer(Locale.forLanguageTag("uk")).render(screen, null);

        assertThat(rendered.html()).isEqualTo("<b>A&amp;B</b> · учасників: 3");
        assertThat(rendered.keyboard().getKeyboard().getFirst()).extracting(InlineKeyboardButton::getText)
            .containsExactly("Закрити", "Закрити");
    }

    @Test
    void theLimitCountsVisibleText() {
        assertThat(renderer.render(Screen.of(bold("x".repeat(4096))), null).html()).hasSize(4096 + 7);
        assertThatThrownBy(() -> renderer.render(Screen.of(bold("x".repeat(4097))), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("4097")
            .hasMessageContaining("4096");
    }

    @Test
    void aCaptionOver1024VisibleCharactersFails() {
        assertThatThrownBy(() -> renderer.render(Screen.photo(Media.id("f"), Text.of("x".repeat(1025))), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("1025")
            .hasMessageContaining("1024");
        assertThatThrownBy(() -> renderer.render(Screen.caption(Text.of("x".repeat(1025))), null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCaptionLimitCountsVisibleText() {
        assertThat(renderer.render(Screen.photo(Media.id("f"), bold("x".repeat(1024))), null).html())
            .hasSize(1024 + 7);
    }

    @Test
    void aCaptionIsRenderedInTheViewersLanguage() {
        var screen = Screen.photo(Media.id("f"), t("consumer.card", "A&B", 3));

        var rendered = renderer(Locale.forLanguageTag("uk")).render(screen, null);

        assertThat(rendered.html()).isEqualTo("<b>A&amp;B</b> · учасників: 3");
    }

    @Test
    void aMediaScreenWithoutCaptionHasNoHtml() {
        assertThat(renderer.render(Screen.sticker(Media.id("f")), null).html()).isNull();
        assertThat(renderer.render(Screen.unchanged(), null).html()).isNull();
    }

    @Test
    void theRenderedScreenKeepsItsBody() {
        var screen = Screen.photo(Media.id("f"), Text.of("c"));

        assertThat(renderer.render(screen, null).body()).isEqualTo(screen.body());
    }

    @Test
    void onlyAScreenThatIsAMessageCanBeSent() {
        assertThat(renderer.render(Screen.of(Text.of("x")), null).sendable()).isTrue();
        assertThat(renderer.render(Screen.photo(Media.id("f")), null).sendable()).isTrue();
        assertThat(renderer.render(Screen.caption(Text.of("c")), null).sendable()).isFalse();
        assertThat(renderer.render(Screen.unchanged(), null).sendable()).isFalse();
    }

    @Test
    void anUnhandledActionFails() {
        var screen = Screen.of(Text.of("x")).row(Button.of("Go", new Unhandled(1)));

        assertThatThrownBy(() -> renderer.render(screen, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unhandled");
    }

    @Test
    void emptyTextFails() {
        assertThatThrownBy(() -> renderer.render(Screen.of(Text.of(bold(""))), null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noButtonsNoKeyboard() {
        assertThat(renderer.render(Screen.of(Text.of("x")), null).keyboard()).isNull();
    }

    @Test
    void aRawButtonIsKeptAsIs() {
        var raw = InlineKeyboardButton.builder().text("Pay").pay(true).build();

        var rendered = renderer.render(Screen.of(Text.of("x")).row(Button.raw(raw)), null);

        assertThat(rendered.keyboard().getKeyboard().getFirst().getFirst()).isSameAs(raw);
    }

    private static ScreenRenderer renderer(Locale locale) {
        return new ScreenRenderer(labels(locale), type -> type == OpenBoard.class);
    }

    private static BotLabels labels(Locale locale) {
        var library = new ResourceBundleMessageSource();
        library.setBasenames("sessionbot-labels");
        library.setDefaultEncoding("UTF-8");
        library.setFallbackToSystemLocale(false);
        var consumer = new ResourceBundleMessageSource();
        consumer.setBasenames("test-consumer-labels");
        consumer.setDefaultEncoding("UTF-8");
        consumer.setFallbackToSystemLocale(false);
        library.setParentMessageSource(consumer);
        return new BotLabels(library, user -> locale);
    }

    @CallbackAction("zz")
    record Unhandled(long id) {
    }
}
