package io.github.baevkir.sessionbot.fixtures;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.annotation.BotCommand;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.annotation.RenderingOption;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@BotCommand(value = "order", description = "Order fixture", hidden = false)
public class OrderCommand {

    private final List<String> capturedContextAnswers = new ArrayList<>();

    @CommandMethod(arguments = "buy&{product}")
    public Mono<SendMessage> buy(@Parameter("product") String product, CommandContext context) {
        capturedContextAnswers.clear();
        capturedContextAnswers.addAll(context.getAnswers());
        return Mono.just(SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("buy:" + product).build());
    }

    @CommandMethod(arguments = "qty&{count}")
    public SendMessage qty(@Parameter("count") Long count) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("qty:" + count).build();
    }

    @CommandMethod(arguments = "schedule&{date}")
    public SendMessage schedule(@Parameter("date") LocalDate date) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("date:" + date).build();
    }

    @CommandMethod(arguments = "note&{required}&{optional}")
    public SendMessage note(
        @Parameter("required") String required,
        @Parameter(value = "optional", required = false) String optional) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("note:" + required + "/" + optional).build();
    }

    @CommandMethod(arguments = "size&{size}")
    public SendMessage size(@Parameter(value = "size", rendering = @Rendering(options = {
        @RenderingOption(value = "s", displayValue = "Small"),
        @RenderingOption(value = "m", displayValue = "Medium")}, onlyOptions = true)) String size) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("size:" + size).build();
    }

    @CommandMethod(arguments = "color&{color}")
    public SendMessage color(@Parameter("color") Color color) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("color:" + color).build();
    }

    @CommandMethod(arguments = "plan&{plan}")
    public SendMessage plan(@Parameter(value = "plan",
        rendering = @Rendering(optionsProvider = PlanOptions.class, onlyOptions = true)) String plan) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("plan:" + plan).build();
    }

    @CommandMethod(arguments = "tip&{tip}")
    public SendMessage tip(@Parameter(value = "tip", rendering = @Rendering(options = {
        @RenderingOption("5"), @RenderingOption("10")})) String tip) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("tip:" + tip).build();
    }

    @CommandMethod(arguments = "gift&{wrap}")
    public SendMessage gift(@Parameter(value = "wrap", required = false,
        rendering = @Rendering(options = {@RenderingOption("yes")}, onlyOptions = true)) String wrap) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("gift:" + wrap).build();
    }

    @CommandMethod(arguments = "tone&{tone}")
    public SendMessage tone(@Parameter("tone") Tone tone) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("tone:" + tone.name()).build();
    }

    @CommandMethod(arguments = "broken&{plan}")
    public SendMessage broken(@Parameter(value = "plan",
        rendering = @Rendering(optionsProvider = FailingOptions.class, onlyOptions = true)) String plan) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("broken:" + plan).build();
    }

    @CommandMethod(arguments = "book&{plan}&{qty}")
    public SendMessage book(@Parameter(value = "plan",
        rendering = @Rendering(optionsProvider = PlanOptions.class, onlyOptions = true)) String plan,
        @Parameter("qty") Long qty) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("book:" + plan + "/" + qty).build();
    }

    @CommandMethod(arguments = "empty&{choice}")
    public SendMessage empty(@Parameter(value = "choice",
        rendering = @Rendering(optionsProvider = NoOptions.class, onlyOptions = true)) String choice) {
        return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("empty:" + choice).build();
    }

    public List<String> capturedContextAnswers() {
        return capturedContextAnswers;
    }

    public enum Color { RED, GREEN }

    public enum Tone {
        @JsonProperty("warm") WARM,
        @JsonProperty("cool") COOL
    }
}
