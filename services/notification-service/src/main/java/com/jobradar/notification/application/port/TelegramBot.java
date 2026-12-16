package com.jobradar.notification.application.port;

import java.util.Optional;

/** What the binding flow needs from the bot. */
public interface TelegramBot {

    boolean configured();

    /** The bot's @username, for the t.me deep link. */
    Optional<String> username();

    /** Best effort: tells the chat whether the binding worked. A failure here never undoes a binding. */
    void reply(long chatId, String text);
}
