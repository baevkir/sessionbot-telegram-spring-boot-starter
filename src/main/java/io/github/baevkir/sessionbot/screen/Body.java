package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.text.Text;

import java.util.List;
import java.util.Objects;

/**
 * What a {@link Screen} shows besides its keyboard; the library picks the Telegram method from it. Later versions
 * may add kinds and components, so a switch over it needs a {@code default} branch.
 */
public sealed interface Body
    permits Body.TextBody, Body.MediaBody, Body.CaptionBody, Body.UnchangedBody, Body.AlbumBody {

    record TextBody(Text text) implements Body {

        public TextBody {
            Objects.requireNonNull(text, "text");
        }
    }

    /** A single file with its caption, empty when it has none. */
    record MediaBody(MediaKind kind, Media media, Text caption) implements Body {

        public MediaBody {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(media, "media");
            Objects.requireNonNull(caption, "caption");
        }
    }

    /** A new caption for the media a card already shows; it changes a message and is never sent. */
    record CaptionBody(Text caption) implements Body {

        public CaptionBody {
            Objects.requireNonNull(caption, "caption");
        }
    }

    /** The card's content as it is, for a new keyboard only; it changes a message and is never sent. */
    record UnchangedBody() implements Body {
    }

    /** Files sent together as one album, each a screen of its own; it is only sent. */
    record AlbumBody(List<Screen> items) implements Body {

        public AlbumBody {
            items = List.copyOf(items);
        }
    }
}
