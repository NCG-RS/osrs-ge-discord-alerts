package com.ncg.gediscordbot.service;

import com.ncg.gediscordbot.entity.Item;
import com.ncg.gediscordbot.entity.PriceTarget;
import com.ncg.gediscordbot.model.GePriceInfo;
import com.ncg.gediscordbot.repository.ItemRepository;
import com.ncg.gediscordbot.repository.PriceTargetRepository;
import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Scheduler that periodically checks if any price targets have been reached
 */
@Service
@Slf4j
public class PriceCheckerScheduler {

    @Autowired
    private PriceTargetRepository priceTargetRepository;
	@Autowired
	private ItemRepository itemRepository;

    @Autowired
    private GEPriceService gepriceService;

    @Autowired
    private JDA jda;

//    /*
//     * Run the price checker every 5 minutes (adjust as needed)
//     * Cron: "0 */5 * * * *" = every 5 minutes
//     * For testing, you might use: "0 * * * * *" = every minute
//     */
    @Scheduled(cron = "0 */10 * * * *")
    public void checkPriceTargets() {

		List<Item> items = itemRepository.findAll();
        log.info("Starting price target check...");

        // Get all price targets
        List<PriceTarget> allTargets = priceTargetRepository.findAll();

        if (allTargets.isEmpty()) {
            log.debug("No price targets to check");
            return;
        }

        // Group targets by item to reduce API calls
        java.util.Map<Item, List<PriceTarget>> targetsByItem = new java.util.HashMap<>();
        for (PriceTarget target : allTargets) {
            targetsByItem.computeIfAbsent(target.getItem(), k -> new ArrayList<>()).add(target);
        }

        // Check each item's price against its targets
        for (java.util.Map.Entry<Item, List<PriceTarget>> entry : targetsByItem.entrySet()) {
            Item item = entry.getKey();
            List<PriceTarget> targets = entry.getValue();

            // Fetch the current price
            GePriceInfo currentPriceInfo = gepriceService.fetchLatestPrice(item.getId());

            if (currentPriceInfo == null) {
                log.warn("Could not fetch price for item: {} (ID: {})", item.getItemName(), item.getId());
                continue;
            }

            log.debug("Item: {} (ID: {}), Current Price: {}", item.getItemName(), item.getId(), currentPriceInfo);

            // Log configured targets for this item
            java.text.NumberFormat nf = java.text.NumberFormat.getIntegerInstance();
            StringBuilder configured = new StringBuilder();
            for (PriceTarget t : targets) {
                configured.append(t.getTargetType()).append(" ").append(nf.format(t.getTargetPrice())).append("; ");
            }
            log.info("Configured targets for item: {} (ID: {}): {}", item.getItemName(), item.getId(), configured.toString());

            // Track whether any target was met for summary logging
            boolean anyMet = false;

            // Check each target
            List<PriceTarget> targetsToRemove = new ArrayList<>();
            for (PriceTarget target : targets) {
                boolean targetReached = false;
                int targetSpecificPrice = 0;

                // Evaluate the target against the appropriate current price
                int currentValForTarget = (target.getTargetType() == PriceTarget.TargetType.ABOVE)
                        ? currentPriceInfo.getSellPrice() : currentPriceInfo.getBuyPrice();

                if (target.getTargetType() == PriceTarget.TargetType.ABOVE && currentPriceInfo.getSellPrice() >= target.getTargetPrice()) {
                    targetReached = true;
                    targetSpecificPrice = currentPriceInfo.getSellPrice();
                    log.info("HIGH price target reached for item: {} , Target: {}, Current: {}",
                            item.getItemName(),  target.getTargetPrice(), currentPriceInfo);
                } else if (target.getTargetType() == PriceTarget.TargetType.BELOW && currentPriceInfo.getBuyPrice() <= target.getTargetPrice()) {
                    targetReached = true;
                    targetSpecificPrice = currentPriceInfo.getBuyPrice();
                    log.info("LOW price target reached for item: {} , Target: {}, Current: {}",
                            item.getItemName(), target.getTargetPrice(), currentPriceInfo);
                }

                // Log evaluation of this specific target
                log.info("Evaluated target for item {} (ID: {}) - type: {}, targetPrice: {}, currentValue: {}, met: {}",
                        item.getItemName(), item.getId(), target.getTargetType(), nf.format(target.getTargetPrice()),
                        currentValForTarget == 0 ? "n/a" : nf.format(currentValForTarget), targetReached);

                if (targetReached) {
                    anyMet = true;
                }

                if (targetReached) {
                    // Send Discord notification
                    sendPriceAlert(target, item, targetSpecificPrice);

                    // Mark target for removal
                    targetsToRemove.add(target);
                }
            }

            // Summary log about whether any targets were met
            log.info("Any targets met for item: {} (ID: {}): {}", item.getItemName(), item.getId(), anyMet);

            // Remove reached targets
            if (!targetsToRemove.isEmpty()) {
                priceTargetRepository.deleteAll(targetsToRemove);
                log.info("Removed {} reached price targets for item: {}", targetsToRemove.size(), item.getItemName());
            }
        }

        log.info("Price target check completed");
    }

    /**
     * Send a Discord alert message when a price target is reached
     *
     * @param target The price target that was reached
     * @param item The item
     * @param currentPrice The current price
     */
    private void sendPriceAlert(PriceTarget target, Item item, Integer currentPrice) {
        try {
            TextChannel channel = jda.getTextChannelById(target.getDiscordChannelId());

            if (channel == null) {
                log.error("Could not find Discord channel with ID: {}", target.getDiscordChannelId());
                return;
            }

            // Build an embed including the item icon (if available)
            EmbedBuilder eb = buildAlertEmbed(target, item, currentPrice);
            channel.sendMessageEmbeds(eb.build()).queue(
                    success -> log.info("Alert embed sent to channel: {}", target.getDiscordChannelId()),
                    failure -> log.error("Failed to send alert embed: {}", failure.getMessage())
            );

        } catch (Exception e) {
            log.error("Error sending price alert: {}", e.getMessage(), e);
        }
    }

    /**
     * Build an embed for the alert including the GE-Tracker link and item icon thumbnail if available.
     */
    private EmbedBuilder buildAlertEmbed(PriceTarget target, Item item, Integer currentPrice) {
        EmbedBuilder eb = new EmbedBuilder();
        eb.setTitle("📊 Price Target Alert — " + item.getItemName() + " (ID: " + item.getId() + ")");

        NumberFormat nf = NumberFormat.getIntegerInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("**Target Type:** ").append(target.getTargetType()).append("\n");
        sb.append("**Target Price:** ").append(nf.format(target.getTargetPrice())).append("\n");
        sb.append("**Current Price:** ").append(currentPrice != null ? nf.format(currentPrice) : "n/a").append("\n\n");
        sb.append("🔗 GE-Tracker: https://www.ge-tracker.com/item/").append(item.getId());

        eb.setDescription(sb.toString());

        try {
            String iconUrl = gepriceService.fetchItemIconUrl(item.getId());
            if (iconUrl != null && !iconUrl.isEmpty()) {
                eb.setThumbnail(iconUrl);
            }
        } catch (Exception e) {
            log.warn("Could not fetch icon for embed for item {}: {}", item.getId(), e.getMessage());
        }

        return eb;
    }

    /**
     * Build a formatted alert message
     *
     * @param target The price target that was reached
     * @param item The item
     * @param currentPrice The current price
     * @return The formatted message
     */
    private String buildAlertMessage(PriceTarget target, Item item, Integer currentPrice) {
        // kept for backward compatibility (not used) - return plain string fallback
        NumberFormat nf = NumberFormat.getIntegerInstance();
        StringBuilder message = new StringBuilder();
        message.append("📊 **Price Target Alert**\n\n");
        message.append("**Item:** ").append(item.getItemName()).append(" (ID: ").append(item.getId()).append(")\n");
        message.append("**Target Type:** ").append(target.getTargetType()).append("\n");
        message.append("**Target Price:** ").append(nf.format(target.getTargetPrice())).append("\n");
        message.append("**Current Price:** ").append(currentPrice != null ? nf.format(currentPrice) : "n/a").append("\n\n");
        message.append("🔗 GE-Tracker: https://www.ge-tracker.com/item/").append(item.getId()).append("\n");

        return message.toString();
    }
}
