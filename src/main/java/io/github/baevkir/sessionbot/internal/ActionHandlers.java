package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import org.springframework.aop.framework.autoproxy.AutoProxyUtils;
import org.springframework.aop.scope.ScopedProxyUtils;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Finds the {@link OnCallback} methods of every bean once the singletons exist, as {@code @EventListener}
 * methods are found, and registers each as an {@link ActionCommand}. A misdeclared handler fails startup,
 * naming its method.
 */
public class ActionHandlers implements SmartInitializingSingleton {

    private final ApplicationContext applicationContext;
    private final CommandsFactory commandsFactory;
    private final boolean resolveBeans;

    public ActionHandlers(ApplicationContext applicationContext, CommandsFactory commandsFactory) {
        this(applicationContext, commandsFactory, true);
    }

    /** Without {@code resolveBeans}, for the startup checks only: guards and options providers are not looked up. */
    public ActionHandlers(ApplicationContext applicationContext, CommandsFactory commandsFactory,
                          boolean resolveBeans) {
        this.applicationContext = applicationContext;
        this.commandsFactory = commandsFactory;
        this.resolveBeans = resolveBeans;
    }

    @Override
    public void afterSingletonsInstantiated() {
        var beanFactory = (ConfigurableListableBeanFactory) applicationContext.getAutowireCapableBeanFactory();
        var actions = new ArrayList<ActionCommand>();
        var handlers = new HashMap<Class<?>, String>();
        for (var beanName : beanFactory.getBeanNamesForType(Object.class)) {
            if (ScopedProxyUtils.isScopedTarget(beanName)) {
                continue;
            }
            var beanType = AutoProxyUtils.determineTargetClass(beanFactory, beanName);
            if (beanType == null || !AnnotationUtils.isCandidateClass(beanType, OnCallback.class)) {
                continue;
            }
            var methods = MethodIntrospector.selectMethods(beanType, (MethodIntrospector.MetadataLookup<OnCallback>)
                method -> AnnotatedElementUtils.findMergedAnnotation(method, OnCallback.class));
            if (methods.isEmpty()) {
                continue;
            }
            var bean = beanFactory.getBean(beanName);
            for (var method : methods.keySet()) {
                actions.add(action(bean, ClassUtils.getUserClass(beanType), method, handlers));
            }
        }
        commandsFactory.registerActions(actions);
    }

    private ActionCommand action(Object bean, Class<?> beanType, Method method, Map<Class<?>, String> handlers) {
        var handler = beanType.getSimpleName() + "." + method.getName();
        var actionTypes = Arrays.stream(method.getParameterTypes())
            .filter(type -> type.isAnnotationPresent(CallbackAction.class))
            .toList();
        if (actionTypes.size() != 1) {
            throw new IllegalStateException("The @OnCallback method " + handler + " takes " + actionTypes.size()
                + " @CallbackAction records; it must take exactly one");
        }
        ActionType action;
        try {
            action = ActionType.of(actionTypes.getFirst());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("The @OnCallback method " + handler + ": " + ex.getMessage(), ex);
        }
        var other = handlers.putIfAbsent(action.type(), handler);
        if (other != null) {
            throw new IllegalStateException(action.type().getSimpleName() + " is handled by two @OnCallback methods, "
                + other + " and " + handler);
        }
        return new ActionCommand(bean, method, action, applicationContext, resolveBeans);
    }
}
