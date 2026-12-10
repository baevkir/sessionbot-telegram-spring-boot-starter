package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScreenTest {

    private final Screen lists = Screen.of(Text.of("Lists"))
        .grid(2, List.of(1L, 2L, 3L), id -> Button.of("L" + id, new OpenBoard(id)))
        .row(Button.data("New", "/new"));

    @Test
    void aPhotoScreenKeepsItsMediaCaptionAndKeyboard() {
        var screen = Screen.photo(Media.id("file"), Text.of("chart")).row(Button.close()).silent();

        assertThat(screen.body()).isEqualTo(new Body.MediaBody(MediaKind.PHOTO, Media.id("file"), Text.of("chart")));
        assertThat(screen.buttons()).containsExactly(Button.close());
        assertThat(screen.isSilent()).isTrue();
        assertThat(screen.text()).isEqualTo(Text.of());
    }

    @Test
    void aTextScreenHasATextBody() {
        assertThat(Screen.of(Text.of("x")).body()).isEqualTo(new Body.TextBody(Text.of("x")));
    }

    @Test
    void eachMediaFactoryNamesItsKind() {
        var media = Media.id("file");

        assertThat(List.of(Screen.photo(media), Screen.document(media), Screen.video(media), Screen.animation(media),
                Screen.audio(media), Screen.voice(media), Screen.videoNote(media), Screen.sticker(media)))
            .extracting(screen -> ((Body.MediaBody) screen.body()).kind())
            .containsExactly(MediaKind.PHOTO, MediaKind.DOCUMENT, MediaKind.VIDEO, MediaKind.ANIMATION,
                MediaKind.AUDIO, MediaKind.VOICE, MediaKind.VIDEO_NOTE, MediaKind.STICKER);
    }

    @Test
    void aMediaScreenWithoutCaptionHasAnEmptyOne() {
        var media = Media.id("file");

        assertThat(List.of(Screen.photo(media), Screen.sticker(media), Screen.videoNote(media)))
            .extracting(screen -> ((Body.MediaBody) screen.body()).caption())
            .containsOnly(Text.of());
    }

    @Test
    void eachCaptionedFactoryKeepsItsCaption() {
        var media = Media.id("file");
        var caption = Text.of("c");

        assertThat(List.of(Screen.photo(media, caption), Screen.document(media, caption), Screen.video(media, caption),
                Screen.animation(media, caption), Screen.audio(media, caption), Screen.voice(media, caption)))
            .extracting(screen -> ((Body.MediaBody) screen.body()).caption())
            .containsOnly(caption);
    }

    @Test
    void aCaptionOrKeyboardChangeIsABodyOfItsOwn() {
        assertThat(Screen.caption(Text.of("stale")).body()).isEqualTo(new Body.CaptionBody(Text.of("stale")));
        assertThat(Screen.unchanged().row(Button.close()).body()).isEqualTo(new Body.UnchangedBody());
    }

    @Test
    void equalScreensOfEveryKindAreEqual() {
        var bytes = new byte[] {1, 2};

        assertThat(Screen.photo(Media.bytes("c.png", bytes), Text.of("c")))
            .isEqualTo(Screen.photo(Media.bytes("c.png", bytes.clone()), Text.of("c")))
            .isNotEqualTo(Screen.document(Media.bytes("c.png", bytes), Text.of("c")));
        assertThat(Screen.caption(Text.of("c"))).isEqualTo(Screen.caption(Text.of("c")));
        assertThat(Screen.unchanged()).isEqualTo(Screen.unchanged()).isNotEqualTo(Screen.unchanged().silent());
    }

    @Test
    void aMediaScreenNeedsItsMedia() {
        assertThatThrownBy(() -> Screen.photo(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.photo(Media.id("file"), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.caption(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void anAlbumKeepsItsItemsInOrder() {
        var first = Screen.photo(Media.id("a"), Text.of("first"));
        var second = Screen.video(Media.id("b"));
        var items = new ArrayList<>(List.of(first, second));

        var album = Screen.album(items);
        items.clear();

        assertThat(album.items()).containsExactly(first, second);
        assertThat(album.body()).isEqualTo(new Body.AlbumBody(List.of(first, second)));
        assertThat(Screen.album(first, second)).isEqualTo(album);
        assertThat(first.items()).isEmpty();
    }

    @Test
    void anAlbumNeedsItsItems() {
        assertThatThrownBy(() -> Screen.album((List<Screen>) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.album(Screen.photo(Media.id("a")), null))
            .isInstanceOf(NullPointerException.class);
    }

    @Test
    void gridWraps() {
        assertThat(lists.keyboard().rows()).extracting(List::size).containsExactly(2, 1, 1);
    }

    @Test
    void buttonsInOrder() {
        assertThat(lists.buttons()).extracting(Button::label).containsExactly("L1", "L2", "L3", "New");
    }

    @Test
    void findsAButtonByLabel() {
        assertThat(lists.button("L2").flatMap(Button::action)).contains(new OpenBoard(2));
        assertThat(lists.button("missing")).isEmpty();
    }

    @Test
    void theTextIsKept() {
        assertThat(lists.text()).isEqualTo(Text.of("Lists"));
    }

    @Test
    void equalityIsStructural() {
        assertThat(Screen.of(Text.of("x")).row(Button.data("a", "/a")))
            .isEqualTo(Screen.of(Text.of("x")).row(Button.data("a", "/a")))
            .isNotEqualTo(Screen.of(Text.of("x")).row(Button.data("a", "/b")));
    }

    @Test
    void aSilentScreenIsACopyMarkedSilent() {
        var base = Screen.of(Text.of("x")).row(Button.data("a", "/a"));

        var silent = base.silent();

        assertThat(silent.isSilent()).isTrue();
        assertThat(base.isSilent()).isFalse();
        assertThat(silent.text()).isEqualTo(base.text());
        assertThat(silent.keyboard()).isEqualTo(base.keyboard());
    }

    @Test
    void theRowMethodsKeepTheScreenSilent() {
        var screen = Screen.of(Text.of("x")).silent()
            .row(Button.data("a", "/a"))
            .grid(1, List.of(Button.data("b", "/b")))
            .grid(1, List.of(1), number -> Button.data("n" + number, "/n"))
            .keyboard(Keyboard.of().row(Button.data("Back", "/back")));

        assertThat(screen.isSilent()).isTrue();
    }

    @Test
    void silenceIsPartOfEquality() {
        assertThat(Screen.of(Text.of("x")).silent())
            .isEqualTo(Screen.of(Text.of("x")).silent())
            .isNotEqualTo(Screen.of(Text.of("x")));
    }

    @Test
    void nullButtonsAndEmptyRowsAreDropped() {
        var screen = Screen.of(Text.of("x")).row(null, Button.data("a", "/a")).row((Button) null).row();
        assertThat(screen.keyboard().rows()).containsExactly(List.of(Button.data("a", "/a")));
    }

    @Test
    void aGridSkipsNullButtons() {
        var keyboard = Keyboard.of().grid(2, List.of(1, 2, 3), number -> number == 2 ? null : Button.data("n" + number, "/n"));
        assertThat(keyboard.rows()).hasSize(1);
        assertThat(keyboard.buttons()).extracting(Button::label).containsExactly("n1", "n3");
    }

    @Test
    void aKeyboardFragmentAppends() {
        var back = Keyboard.of().row(Button.data("Back", "/back"));
        var screen = Screen.of(Text.of("x")).row(Button.data("a", "/a")).keyboard(back);
        assertThat(screen.buttons()).containsExactly(Button.data("a", "/a"), Button.data("Back", "/back"));
    }

    @Test
    void aScreenIsImmutable() {
        var base = Screen.of(Text.of("x"));
        base.row(Button.data("a", "/a"));
        assertThat(base.buttons()).isEmpty();
    }

    @Test
    void aGridNeedsAPositiveWidth() {
        assertThatThrownBy(() -> Keyboard.of().grid(0, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eachPlaceContactDiceAndPollFactoryKeepsItsData() {
        assertThat(Screen.location(50.45, 30.52).body()).isEqualTo(new Body.LocationBody(50.45, 30.52, null));
        assertThat(Screen.liveLocation(50.45, 30.52, Duration.ofHours(1)).body())
            .isEqualTo(new Body.LocationBody(50.45, 30.52, Duration.ofHours(1)));
        assertThat(Screen.venue(50.45, 30.52, "Office", "Main st. 1").body())
            .isEqualTo(new Body.VenueBody(50.45, 30.52, "Office", "Main st. 1"));
        assertThat(Screen.contact("+380001112233", "Ann").body())
            .isEqualTo(new Body.ContactBody("+380001112233", "Ann"));
        assertThat(Screen.dice().body()).isEqualTo(new Body.DiceBody(null));
        assertThat(Screen.dice("🎯").body()).isEqualTo(new Body.DiceBody("🎯"));
        assertThat(Screen.poll("Lunch?", List.of("Pizza", "Soup")).body())
            .isEqualTo(new Body.PollBody("Lunch?", List.of("Pizza", "Soup"), null));
    }

    @Test
    void onlyAPollIsAnonymousOrNot() {
        var poll = Screen.poll("Lunch?", List.of("Pizza", "Soup")).row(Button.data("Go", "/go")).silent();

        var named = poll.anonymous(false);

        assertThat(named.body()).isEqualTo(new Body.PollBody("Lunch?", List.of("Pizza", "Soup"), false));
        assertThat(named.keyboard()).isEqualTo(poll.keyboard());
        assertThat(named.isSilent()).isTrue();
        assertThatThrownBy(() -> Screen.dice().anonymous(true)).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("poll");
    }

    @Test
    void aPollKeepsItsOwnCopyOfTheOptions() {
        var options = new ArrayList<>(List.of("Pizza", "Soup"));
        var poll = Screen.poll("Lunch?", options);

        options.add("Salad");

        assertThat(((Body.PollBody) poll.body()).options()).containsExactly("Pizza", "Soup");
    }

    @Test
    void aPlaceContactDiceOrPollNeedsItsData() {
        assertThatThrownBy(() -> Screen.liveLocation(1, 2, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.venue(1, 2, null, "a")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.contact("+1", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.dice(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Screen.poll(null, List.of("a", "b"))).isInstanceOf(NullPointerException.class);
    }
}
