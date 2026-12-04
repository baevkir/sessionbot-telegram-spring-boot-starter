package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.FileDownloader;
import reactor.core.publisher.Mono;

/** Without a token: every download fails, since there are no bytes to return. */
public class OfflineFileDownloader implements FileDownloader {

    @Override
    public Mono<byte[]> download(String fileId, long maxBytes) {
        return Mono.error(new IllegalStateException("sessionbot.telegram.token or bot-username is not set, so no file can be downloaded"));
    }
}
