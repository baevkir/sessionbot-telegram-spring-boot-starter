package io.github.baevkir.sessionbot.screen;

import java.util.Arrays;
import java.util.Objects;

/** A file a screen shows: one Telegram already has, a URL Telegram fetches, or bytes uploaded with the screen. */
public sealed interface Media permits Media.Id, Media.Url, Media.Bytes {

    /** A file Telegram already has, by the {@code file_id} it gave. */
    static Media id(String fileId) {
        return new Id(fileId);
    }

    static Media url(String url) {
        return new Url(url);
    }

    /** Bytes uploaded under {@code name}, whose extension tells Telegram the file's type. */
    static Media bytes(String name, byte[] bytes) {
        return new Bytes(name, bytes);
    }

    record Id(String fileId) implements Media {

        public Id {
            Objects.requireNonNull(fileId, "fileId");
        }
    }

    record Url(String url) implements Media {

        public Url {
            Objects.requireNonNull(url, "url");
        }
    }

    /** Bytes kept as a copy and compared by content, so a screen of the same file is equal. */
    record Bytes(String name, byte[] bytes) implements Media {

        public Bytes {
            Objects.requireNonNull(name, "name");
            bytes = Objects.requireNonNull(bytes, "bytes").clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Bytes that && name.equals(that.name) && Arrays.equals(bytes, that.bytes);
        }

        @Override
        public int hashCode() {
            return 31 * name.hashCode() + Arrays.hashCode(bytes);
        }

        @Override
        public String toString() {
            return "Bytes[name=" + name + ", length=" + bytes.length + "]";
        }
    }
}
