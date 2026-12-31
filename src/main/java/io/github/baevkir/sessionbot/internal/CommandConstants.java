package io.github.baevkir.sessionbot.internal;

public interface CommandConstants {
    String COMMAND_START = "/";
    String ADDRESSEE_SEPARATOR = "@";
    String COMMAND_PARAMETERS_SEPARATOR = "?";
    String PARAMETER_SEPARATOR = "&";
    String KEY_VALUE_SEPARATOR = ":";
    String DYNAMIC_PARAMETERS_SEPARATOR = "#";

    int MAX_CALLBACK_BYTES = 64;
    String NULL_ANSWER = "null";

    String REFRESH_CONTEXT_DYNAMIC_PARAM = "refreshContext";
    String SKIP_ANSWER_DYNAMIC_PARAM = "skip";
    String ANSWER_POSITION_DYNAMIC_PARAM = "at";
    /** Marks a card form's button; with a value, the card's event. */
    String FORM_DYNAMIC_PARAM = "form";
    String FORM_SAVE = "save";
    String FORM_CANCEL = "cancel";
    String FORM_BACK = "back";
}
