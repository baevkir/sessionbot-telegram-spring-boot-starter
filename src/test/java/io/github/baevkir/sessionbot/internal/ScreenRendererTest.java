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

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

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

    @Test
    void anAlbumRendersEachItemsCaption() {
        var album = Screen.album(Screen.photo(Media.id("a"), t("consumer.card", "A&B", 3)), Screen.video(Media.id("b")))
            .silent();

        var rendered = renderer(Locale.forLanguageTag("uk")).render(album, null);

        assertThat(rendered.items()).extracting(ScreenRenderer.Rendered::html)
            .containsExactly("<b>A&amp;B</b> · учасників: 3", null);
        assertThat(rendered.html()).isNull();
        assertThat(rendered.keyboard()).isNull();
        assertThat(rendered.silent()).isTrue();
        assertThat(rendered.sendable()).isTrue();
        assertThat(renderer.render(photo("a"), null).items()).isEmpty();
    }

    @Test
    void aLivePeriodOutside60SecondsTo24HoursFails() {
        for (var seconds : List.of(60L, 86_400L, (long) Integer.MAX_VALUE)) {
            var live = Screen.liveLocation(50.45, 30.52, Duration.ofSeconds(seconds));
            assertThat(renderer.render(live, null).html()).isNull();
        }
        for (var seconds : List.of(59L, 86_401L, 0L, -60L)) {
            var live = Screen.liveLocation(50.45, 30.52, Duration.ofSeconds(seconds));
            assertThatThrownBy(() -> renderer.render(live, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("60 seconds to 24 hours");
        }
    }

    @Test
    void aPollOfOneOrThirteenOptionsFails() {
        var thirteen = IntStream.range(0, 13).mapToObj(String::valueOf).toList();

        assertThat(renderer.render(Screen.poll("Lunch?", thirteen.subList(0, 2)), null).html()).isNull();
        assertThat(renderer.render(Screen.poll("Lunch?", thirteen.subList(0, 12)), null).html()).isNull();
        assertThatThrownBy(() -> renderer.render(Screen.poll("Lunch?", List.of("Pizza")), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("2 to 12");
        assertThatThrownBy(() -> renderer.render(Screen.poll("Lunch?", thirteen), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("2 to 12");
    }

    @Test
    void aPollWithAnEmptyQuestionOrOptionFails() {
        assertThatThrownBy(() -> renderer.render(Screen.poll(" ", List.of("Pizza", "Soup")), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("question");
        assertThatThrownBy(() -> renderer.render(Screen.poll("Lunch?", List.of("Pizza", "")), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("option");
    }

    @Test
    void anAlbumIsSilentWhenItOrAnyItemIs() {
        var quiet = photo("a").silent();

        assertThat(renderer.render(Screen.album(photo("a"), photo("b")), null).silent()).isFalse();
        assertThat(renderer.render(Screen.album(photo("a"), quiet), null).silent()).isTrue();
        assertThat(renderer.render(Screen.album(photo("a"), photo("b")).silent(), null).silent()).isTrue();
    }

    @Test
    void anAlbumOfOneOrElevenFails() {
        var eleven = IntStream.range(0, 11).mapToObj(index -> photo("file" + index)).toList();

        assertThat(renderer.render(Screen.album(eleven.subList(0, 2)), null).items()).hasSize(2);
        assertThat(renderer.render(Screen.album(eleven.subList(0, 10)), null).items()).hasSize(10);
        assertThatThrownBy(() -> renderer.render(Screen.album(photo("a")), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("2 to 10");
        assertThatThrownBy(() -> renderer.render(Screen.album(eleven), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("2 to 10");
    }

    @Test
    void anAlbumMixesOnlyWhatTelegramAllows() {
        var document = Screen.document(Media.id("d"));
        var audio = Screen.audio(Media.id("m"));

        assertThat(renderer.render(Screen.album(photo("a"), Screen.video(Media.id("v"))), null).items()).hasSize(2);
        assertThat(renderer.render(Screen.album(document, document), null).items()).hasSize(2);
        assertThat(renderer.render(Screen.album(audio, audio), null).items()).hasSize(2);
        assertThatThrownBy(() -> renderer.render(Screen.album(document, photo("a")), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("document");
        assertThatThrownBy(() -> renderer.render(Screen.album(audio, document), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("An album of audio cannot hold a document screen");
        assertThatThrownBy(() -> renderer.render(Screen.album(document, audio), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("cannot hold an audio screen");
    }

    @Test
    void anAlbumOrItsItemWithAKeyboardFails() {
        var button = Button.data("Go", "/go");

        assertThatThrownBy(() -> renderer.render(Screen.album(photo("a"), photo("b")).row(button), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("keyboard");
        assertThatThrownBy(() -> renderer.render(Screen.album(photo("a"), photo("b").row(button)), null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("keyboard");
    }

    @Test
    void anAlbumOfStickersFails() {
        var media = Media.id("x");
        var notItems = List.of(Screen.sticker(media), Screen.animation(media), Screen.voice(media),
            Screen.videoNote(media), Screen.of(Text.of("x")), Screen.caption(Text.of("x")), Screen.unchanged(),
            Screen.album(photo("a"), photo("b")));

        for (var item : notItems) {
            assertThatThrownBy(() -> renderer.render(Screen.album(item, item), null))
                .as(item.toString())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("photos, videos, documents or audio");
        }
        assertThatThrownBy(() -> renderer.render(Screen.album(Screen.animation(media), photo("a")), null))
            .hasMessageContaining("not an animation screen");
    }

    @Test
    void anAlbumUploadingTwoFilesOfOneNameFails() {
        var album = Screen.album(Screen.photo(Media.bytes("chart.png", new byte[] {1})),
            Screen.photo(Media.bytes("chart.png", new byte[] {2})));

        assertThatThrownBy(() -> renderer.render(album, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("chart.png");
        assertThat(renderer.render(Screen.album(Screen.photo(Media.bytes("a.png", new byte[] {1})),
            Screen.photo(Media.bytes("b.png", new byte[] {2}))), null).items()).hasSize(2);
    }

    @Test
    void anAlbumIsNoSingleMessage() {
        var single = renderer.render(photo("a"), null);

        assertThat(single.requireSingle()).isSameAs(single);
        assertThatThrownBy(() -> renderer.render(Screen.album(photo("a"), photo("b")), null).requireSingle())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("album");
    }

    private static Screen photo(String fileId) {
        return Screen.photo(Media.id(fileId));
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
