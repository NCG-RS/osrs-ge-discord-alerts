package com.ncg.gediscordbot.config;

import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;
import reactor.netty.tcp.TcpClient;
import reactor.netty.resources.ConnectionProvider;
import io.netty.channel.ChannelOption;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Configuration for WebClient used to make HTTP requests to external APIs
 */
@Configuration
@Slf4j
public class WebClientConfig {

    @Bean
    public WebClient webClient() {
        log.info("Initializing WebClient bean");

        // Configure a connection pool with limits to avoid exhausting resources and to reduce connection resets
        ConnectionProvider provider = ConnectionProvider.builder("ge-client-pool")
                .maxConnections(100) // adjust for your load
                .pendingAcquireTimeout(Duration.ofSeconds(5))
                .maxIdleTime(Duration.ofSeconds(60))
                .build();

        HttpClient httpClient = HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
                .tcpConfiguration(tcpClient ->
                        tcpClient
                                .doOnConnected(connection ->
                                        connection
                                                .addHandlerLast(new ReadTimeoutHandler(30, TimeUnit.SECONDS))
                                                .addHandlerLast(new WriteTimeoutHandler(30, TimeUnit.SECONDS))
                                )
                );

        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl("https://prices.runescape.wiki/api/v1/osrs")
                .defaultHeader("User-Agent", "OSRS-GE-Discord-Bot/1.0")
                .build();
    }
}
