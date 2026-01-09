package com.ncg.gediscordbot;

import com.ncg.gediscordbot.discord.BotReadyListener;
import com.ncg.gediscordbot.discord.SlashCommandListener;
import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.security.auth.login.LoginException;

@SpringBootApplication
@EnableScheduling
@Slf4j
public class GeDiscordBotApplication {

	@Value("${discord.bot.token}")
	private String discordToken;

	@Autowired
	private BotReadyListener botReadyListener;

	@Autowired
	private SlashCommandListener slashCommandListener;

	public static void main(String[] args) {
		SpringApplication.run(GeDiscordBotApplication.class, args);
	}

	@Bean
	public JDA jda() throws LoginException, InterruptedException {
		log.info("Initializing JDA with Discord bot token...");

		JDA jda = JDABuilder.createDefault(discordToken)
				.addEventListeners(botReadyListener, slashCommandListener)
				.enableIntents(GatewayIntent.DIRECT_MESSAGES, GatewayIntent.MESSAGE_CONTENT)
				.build();

		jda.awaitReady();
		log.info("JDA initialized and ready!");
		CommandListUpdateAction commands = slashCommandListener.buildSlashCommands(jda);
		commands.queue();

		return jda;
	}
}
