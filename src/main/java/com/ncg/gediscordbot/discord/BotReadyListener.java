package com.ncg.gediscordbot.discord;

import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Listener that handles the bot ready event
 */
@Component
@Slf4j
public class BotReadyListener extends ListenerAdapter {

    @Override
    public void onReady(@NotNull ReadyEvent event) {
        log.info("Bot is ready! Logged in as: {}", event.getJDA().getSelfUser().getAsTag());
        log.info("Bot is in {} guilds", event.getJDA().getGuilds().size());
    }
}

