package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.i18n.BotLabels;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.util.List;

/**
 * An {@code @OnCallback} method as a hidden command keyed by its action. A tap whose answers no longer
 * give the action, or carry more than its components and parameters, is stale: it is answered with a toast
 * and the handler does not run.
 */
@Slf4j
public class ActionCommand extends DispatcherBotCommand {

    private final ActionType action;
    private final String origin;
    private final int parameterCount;
    private final ApplicationContext applicationContext;

    /** {@code method} is the bean class's own method; it is invoked through {@code bean}, so its proxies apply. */
    public ActionCommand(Object bean, Method method, ActionType action, ApplicationContext applicationContext) {
        this(bean, method, action, applicationContext, true);
    }

    /** Without {@code resolveBeans}, only for the startup checks: guards and options providers are not looked up. */
    public ActionCommand(Object bean, Method method, ActionType action, ApplicationContext applicationContext,
                         boolean resolveBeans) {
        super(CommandsDispatcher.forAction(bean, method, action, applicationContext, resolveBeans),
            GuardResolver.guardTypes(AopUtils.getTargetClass(bean), method), applicationContext, resolveBeans);
        this.action = action;
        this.origin = action.type().getSimpleName() + " (handled by "
            + ClassUtils.getUserClass(AopUtils.getTargetClass(bean)).getSimpleName() + "." + method.getName() + ")";
        this.parameterCount = AnswerParameters.count(method);
        this.applicationContext = applicationContext;
    }

    @Override
    public Publisher<? extends PartialBotApiMethod<?>> process(ConversationState conversation) {
        var tapped = conversation.getCommandUpdate().getAnswers();
        // an action's components start at 0, so a button that moves them is not one this handler built
        var moved = conversation.getCommandUpdate().getDynamicParams().getAnswerPosition().isPresent();
        if (moved || tapped.size() > action.componentCount() + parameterCount || action.decode(tapped).isEmpty()) {
            return stale(conversation, tapped);
        }
        // components appended since the button was built are null, so a typed reply never fills one
        conversation.fillAnswers(action.componentCount(), CommandConstants.NULL_ANSWER);
        return super.process(conversation);
    }

    public ActionType getAction() {
        return action;
    }

    /** The record and its handler, e.g. {@code OpenBoard (handled by BoardActions.open)}, for startup messages. */
    public String origin() {
        return origin;
    }

    private Publisher<? extends PartialBotApiMethod<?>> stale(ConversationState conversation, List<String> tapped) {
        conversation.close();
        var callbackQuery = conversation.getCommandUpdate().getUpdate().getCallbackQuery();
        if (callbackQuery == null) {
            log.debug("The typed action /{} with {} is stale; no tap to answer", action.key(), tapped);
            return Mono.empty();
        }
        log.debug("The tap on /{} with {} is stale for {}", action.key(), tapped, origin);
        return Mono.just(AnswerCallbackQuery.builder()
            .callbackQueryId(callbackQuery.getId())
            .text(applicationContext.getBean(BotLabels.class).staleAction(conversation))
            .build());
    }
}
