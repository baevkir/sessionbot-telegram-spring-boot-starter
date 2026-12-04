package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.menu.CommandMenuService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.ActionType;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import reactor.test.StepVerifier;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class OfflineBeansTest {

    @DisplayName("the offline executor returns null")
    @Test
    void theOfflineExecutorReturnsNull() {
        assertThat(new OfflineMessageExecutor().execute(text())).isNull();
    }

    @DisplayName("every offline send, edit and delete completes empty")
    @Test
    void everyOfflineCallCompletesEmpty() {
        var sender = new OfflineMessageSender();
        var group = SendMediaGroup.builder().chatId("42")
            .medias(List.of(new InputMediaPhoto("photo-1"), new InputMediaPhoto("photo-2"))).build();
        var edit = EditMessageText.builder().chatId("42").messageId(1).text("edited").build();

        StepVerifier.create(sender.send(text())).verifyComplete();
        StepVerifier.create(sender.sendMediaGroup(group)).verifyComplete();
        StepVerifier.create(sender.edit(edit)).verifyComplete();
        StepVerifier.create(sender.delete("42", 1)).verifyComplete();
        StepVerifier.create(sender.delete("42", List.of(1, 2))).verifyComplete();
        StepVerifier.create(sender.execute(SendChatAction.builder().chatId("42").action(ActionType.TYPING.toString()).build()))
            .verifyComplete();
    }

    @DisplayName("the offline bus drops what it is sent")
    @Test
    void theOfflineBusDropsWhatItIsSent() {
        var bus = new OfflineOutboundMessageBus();

        bus.send(text());

        StepVerifier.create(bus.messages()).verifyComplete();
    }

    @DisplayName("the offline menu service completes at once")
    @Test
    void theOfflineMenuServiceCompletesAtOnce() {
        var menus = new OfflineCommandMenuService();

        StepVerifier.create(menus.refresh("42", Fixtures.user("tester"))).verifyComplete();
        StepVerifier.create(menus.reset("42")).verifyComplete();
    }

    @DisplayName("an offline download fails, since there are no bytes to return")
    @Test
    void anOfflineDownloadFails() {
        StepVerifier.create(new OfflineFileDownloader().download("file", 1024))
            .expectError(IllegalStateException.class)
            .verify();
    }

    @DisplayName("the offline menu service overrides every public method, since it is built over nulls")
    @Test
    void theOfflineMenuServiceOverridesEveryPublicMethod() {
        var overridden = Arrays.stream(OfflineCommandMenuService.class.getDeclaredMethods())
            .map(OfflineBeansTest::signature)
            .collect(Collectors.toSet());

        assertThat(Arrays.stream(CommandMenuService.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()) && !Modifier.isStatic(method.getModifiers()))
                .map(OfflineBeansTest::signature))
            .isNotEmpty()
            .allMatch(overridden::contains);
    }

    private static String signature(Method method) {
        return method.getName() + Arrays.toString(method.getParameterTypes());
    }

    private static SendMessage text() {
        return SendMessage.builder().chatId("42").text("hi").build();
    }
}
