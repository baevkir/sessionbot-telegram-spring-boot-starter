package io.github.baevkir.sessionbot.autoconfigure;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/** The condition of {@link ConditionalOnSessionBot}: a blank value counts as not set, as does {@code false}. */
class OnSessionBotCondition extends SpringBootCondition {

    private static final String TOKEN = "sessionbot.telegram.token";
    private static final String BOT_USERNAME = "sessionbot.telegram.bot-username";

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        var environment = context.getEnvironment();
        if (isSet(environment.getProperty(TOKEN)) && isSet(environment.getProperty(BOT_USERNAME))) {
            return ConditionOutcome.match(TOKEN + " and " + BOT_USERNAME + " are set");
        }
        return ConditionOutcome.noMatch(TOKEN + " or " + BOT_USERNAME + " is not set");
    }

    private static boolean isSet(String value) {
        return StringUtils.hasText(value) && !"false".equalsIgnoreCase(value.trim());
    }
}
