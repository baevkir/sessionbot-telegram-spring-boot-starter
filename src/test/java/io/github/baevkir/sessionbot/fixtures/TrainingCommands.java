package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.annotation.Parameter;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.User;

/** {@code @OnCommand} methods; each reply names what it received. */
public class TrainingCommands {

    @OnCommand(value = "today", description = "Today's training")
    public SendMessage today(User from) {
        return reply("today:" + from.getUserName());
    }

    @OnCommand(value = "train", description = "Start a training")
    public SendMessage train(@Parameter("planCode") String planCode) {
        return reply("train:" + planCode);
    }

    @OnCommand(value = "start", description = "Join the bot")
    public SendMessage start() {
        return reply("start");
    }

    @OnCommand("start")
    public SendMessage start(@Parameter("code") String code) {
        return reply("start:" + code);
    }

    @OnCommand(value = "count", description = "Count")
    public SendMessage count(@Parameter("count") Long count) {
        return reply("count:" + count);
    }

    @OnCommand(value = "plan", description = "Plan")
    public SendMessage plan(Plan plan) {
        return reply("plan:" + plan.code() + "/" + plan.weeks());
    }

    @OnCommand(value = "secret", hidden = true, ephemeral = true)
    public SendMessage secret() {
        return reply("secret");
    }

    private static SendMessage reply(String text) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID).text(text).build();
    }

    public record Plan(String code, Long weeks) {
    }
}
