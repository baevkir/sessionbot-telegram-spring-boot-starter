package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.context.ApplicationContext;
import org.springframework.util.Assert;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;


/**
 * Adapts a {@code @BotCommand} bean to {@link RegisteredCommand}. Runs one dispatch step,
 * suspending the context in {@code progress} when more input is needed, and on completion
 * deletes the chat's question and answer messages to keep the conversation clean.
 */
@Slf4j
public class DispatcherBotCommand implements RegisteredCommand {

    private final CommandsDispatcher commandsDispatcher;
    private final ApplicationContext applicationContext;
    private final List<CommandGuard> guards;

    public DispatcherBotCommand(Object handler, ApplicationContext applicationContext) {
        this(handler, new CommandsDispatcher(handler, applicationContext), applicationContext);
    }

    /** Over a dispatcher built for the handler; {@code @Guarded} on the handler's class applies. */
    protected DispatcherBotCommand(Object handler, CommandsDispatcher commandsDispatcher,
                                   ApplicationContext applicationContext) {
        this.commandsDispatcher = commandsDispatcher;
        this.applicationContext = applicationContext;
        this.guards = GuardResolver.guardTypes(AopUtils.getTargetClass(handler)).stream()
            .map(this::resolveGuard)
            .toList();
    }

    public Publisher<? extends PartialBotApiMethod<?>> process(ConversationState commandContext) {
        Assert.isTrue(!ContextState.close.equals(commandContext.getState()), "Cannot process closed context");
        log.debug("Processing command '{}' (state={})", commandsDispatcher.getCommandId(), commandContext.getState());
        // an answer outside its options, or one that does not convert, is asked again before anything runs; the
        // check may call a provider
        return commandsDispatcher.rejectedAnswer(commandContext)
            .<Publisher<? extends PartialBotApiMethod<?>>>map(rejected -> reask(commandContext, rejected))
            .switchIfEmpty(Mono.fromSupplier(() -> dispatch(commandContext)))
            .flatMapMany(Flux::from);
    }

    @Override
    public String getCommandIdentifier() {
        return commandsDispatcher.getCommandId();
    }

    @Override
    public String getDescription(User user) {
        return applicationContext.getBean(BotLabels.class)
            .resolve(commandsDispatcher.getCommandDescription(), user);
    }

    @Override
    public boolean hidden() {
        return commandsDispatcher.isHidden();
    }

    @Override
    public List<CommandGuard> guards() {
        return guards;
    }

    private Publisher<? extends PartialBotApiMethod<?>> reask(ConversationState commandContext,
                                                              CommandsDispatcher.RejectedAnswer rejected) {
        commandContext.dropAnswersFrom(rejected.index()).startProgress();
        return commandsDispatcher.reask(commandContext, rejected);
    }

    /** The regular flow: invoke the command, or prompt for what is missing, then close and clean up. */
    private Publisher<? extends PartialBotApiMethod<?>> dispatch(ConversationState commandContext) {
        var invocationResult = commandsDispatcher.invoke(commandContext);
        if (invocationResult.hasErrors()) {
            return Mono.error(invocationResult.getInvocationError());
        }
        commandContext.commitPendingAnswers(commandContext.getDynamicParams().canSkipAnswer(0));
        if (invocationResult.getInvocationArgument() != null) {
            commandContext.startProgress();
            log.debug("Command '{}' needs more input, prompting user", commandsDispatcher.getCommandId());
            return invocationResult.getInvocationArgument();
        }
        commandContext.close();
        log.debug("Command '{}' complete, cleaning up question/answer messages", commandsDispatcher.getCommandId());
        var removeOldMessages = Flux.<Integer>create(sink -> {
                commandContext.getQuestionMessages().stream()
                    .map(Message::getMessageId)
                    .forEach(sink::next);

                commandContext.getUpdates().forEach(update -> {
                    update.getMessageId().ifPresent(sink::next);
                    update.getCallbackMessage().map(MaybeInaccessibleMessage::getMessageId).ifPresent(sink::next);
                });
                sink.complete();
            })
            .distinct()
            .map(messageId ->
                DeleteMessage.builder()
                    .chatId(commandContext.getChatId())
                    .messageId(messageId)
                    .build()
            );
        return Flux.concat(
            invocationResult.getInvocation(),
            removeOldMessages
        );
    }

    private CommandGuard resolveGuard(Class<? extends CommandGuard> type) {
        try {
            return applicationContext.getBean(type);
        } catch (NoUniqueBeanDefinitionException ex) {
            throw new IllegalStateException("Command '" + commandsDispatcher.getCommandId() + "' is @Guarded by "
                + type.getName() + ", but several beans of that type exist", ex);
        } catch (NoSuchBeanDefinitionException ex) {
            throw new IllegalStateException("Command '" + commandsDispatcher.getCommandId() + "' is @Guarded by "
                + type.getName() + ", but no bean of that type exists", ex);
        }
    }
}
