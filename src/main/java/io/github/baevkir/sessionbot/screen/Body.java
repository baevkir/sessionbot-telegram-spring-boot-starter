package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.text.Text;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * What a {@link Screen} shows besides its keyboard; the library picks the Telegram method from it. Later versions
 * may add kinds and components, so a switch over it needs a {@code default} branch.
 */
public sealed interface Body
    permits Body.TextBody, Body.MediaBody, Body.CaptionBody, Body.UnchangedBody, Body.AlbumBody, Body.LocationBody,
    Body.VenueBody, Body.ContactBody, Body.DiceBody, Body.PollBody {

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

    /** A point on the map; with a period, a live location, which an edit moves until the period ends. */
    record LocationBody(double latitude, double longitude, Duration livePeriod) implements Body {
    }

    record VenueBody(double latitude, double longitude, String title, String address) implements Body {

        public VenueBody {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(address, "address");
        }
    }

    record ContactBody(String phoneNumber, String firstName) implements Body {

        public ContactBody {
            Objects.requireNonNull(phoneNumber, "phoneNumber");
            Objects.requireNonNull(firstName, "firstName");
        }
    }

    /** An animated dice of the emoji's kind; {@code null} for Telegram's default, 🎲. */
    record DiceBody(String emoji) implements Body {
    }

    /** A poll; {@code anonymous} {@code null} for Telegram's default. */
    record PollBody(String question, List<String> options, Boolean anonymous) implements Body {

        public PollBody {
            Objects.requireNonNull(question, "question");
            options = List.copyOf(options);
        }
    }
}
