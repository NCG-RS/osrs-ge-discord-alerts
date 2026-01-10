package com.ncg.gediscordbot.discord;

import com.ncg.gediscordbot.entity.Item;
import com.ncg.gediscordbot.entity.PriceTarget;
import com.ncg.gediscordbot.model.GePriceInfo;
import com.ncg.gediscordbot.repository.ItemRepository;
import com.ncg.gediscordbot.repository.PriceTargetRepository;
import com.ncg.gediscordbot.service.GEPriceService;
import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.time.format.DateTimeFormatter;
import java.text.NumberFormat;

/**
 * Listener that handles slash commands for configuring items and price targets
 */
@Component
@Slf4j
public class SlashCommandListener extends ListenerAdapter {

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private PriceTargetRepository priceTargetRepository;

    @Autowired
    private GEPriceService gePriceService;

    private static final String PRICECHECK_SELECT_PREFIX = "pricecheck_select:";

    public CommandListUpdateAction buildSlashCommands(JDA jda) {
        CommandListUpdateAction commands = jda.updateCommands();
        return registerSlashCommands(commands);
    }

    /**
     * Register all slash commands when the bot is ready
     */
    public CommandListUpdateAction registerSlashCommands(CommandListUpdateAction commands) {
        commands.addCommands(
                        Commands.slash("addpricetarget", "Add a price target for an item")
                                .addOptions(
                                        new OptionData(OptionType.STRING, "itemname", "The name of the item", true),
                                        new OptionData(OptionType.INTEGER, "targetprice", "The target price", true),
                                        new OptionData(OptionType.STRING, "targettype", "ABOVE (alert when price goes above) or BELOW (alert when price goes beBELOW)", true)
                                                .addChoice("ABOVE", "ABOVE")
                                                .addChoice("BELOW", "BELOW"),
                                        new OptionData(OptionType.CHANNEL, "channel", "Discord channel to send alerts to", true)
                                ),
//                        Commands.slash("listpricetargets", "List all price targets for an item")
//                                .addOptions(
//                                        new OptionData(OptionType.STRING, "itemname", "The name of the item", true)
//                                ),
//                        Commands.slash("removepricetarget", "Remove a price target")
//                                .addOptions(
//                                        new OptionData(OptionType.STRING, "itemname", "The name of the item", true),
//                                        new OptionData(OptionType.INTEGER, "targetprice", "The target price to remove", true),
//                                        new OptionData(OptionType.STRING, "targettype", "ABOVE or BELOW", true)
//                                                .addChoice("ABOVE", "ABOVE")
//                                                .addChoice("BELOW", "BELOW")
//                                ),
                        Commands.slash("pricecheck", "Get the current GE price for an item")
                                .addOptions(
                                        new OptionData(OptionType.STRING, "itemname", "The name of the item", true)
                                )
					.setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MESSAGE_SEND))

			);

        log.info("Slash commands registered successfully");
		return commands;
    }

    @Override
    public void onSlashCommandInteraction(@NotNull SlashCommandInteractionEvent event) {
        try {
            String commandName = event.getName();
            log.info("Received slash command: {}", commandName);

            switch (commandName) {
                case "addpricetarget":
                    handleAddPriceTarget(event);
                    break;
//                case "listpricetargets":
//                    handleListPriceTargets(event);
//                    break;
//                case "removepricetarget":
//                    handleRemovePriceTarget(event);
//                    break;
                case "pricecheck":
                    handlePriceCheck(event);
                    break;
                default:
                    event.reply("Unknown command").setEphemeral(true).queue();
            }
        } catch (Exception e) {
            log.error("Error handling slash command", e);
            if (!event.isAcknowledged()) {
                event.reply("❌ An unexpected error occurred while processing your command.").setEphemeral(true).queue();
            }
        }
    }


    private void handlePriceCheck(SlashCommandInteractionEvent event) {
        try {
            var itemNameOpt = event.getOption("itemname");
            if (itemNameOpt == null) {
                event.reply("❌ Item name is required.").setEphemeral(true).queue();
                return;
            }
            String itemName = itemNameOpt.getAsString();

            // Try to find item in the local DB first
            Integer itemId = null;
            var itemOpt = itemRepository.findByItemName(itemName.toLowerCase());
            if (itemOpt.isPresent()) {
                Item item = itemOpt.get();
                item.setActive(true);
                itemId = item.getId();
            } else {
                // Fallback: search local DB fuzzily for up to 5 candidates and present choices if ambiguous
                List<GEPriceService.ItemMatch> candidates = gePriceService.searchItemByName(itemName, 5);
                if (candidates.isEmpty()) {
                    event.reply("❌ Item '" + itemName + "' not found.").setEphemeral(true).queue();
                    return;
                }

                if (candidates.size() == 1) {
                    itemId = candidates.get(0).getId();
                } else {
                    // Multiple candidates - present interactive select menu scoped to this user
                    String selectId = PRICECHECK_SELECT_PREFIX + event.getUser().getId();
                    StringSelectMenu.Builder menuBuilder = StringSelectMenu.create(selectId)
                            .setPlaceholder("Select the item you meant")
                            .setRequiredRange(1, 1);
                    for (GEPriceService.ItemMatch m : candidates) {
                        String label = m.getName();
                        String value = String.valueOf(m.getId());
                        String description = "ID: " + value;
                        menuBuilder.addOption(label, value, description);
                    }
                    StringSelectMenu menu = menuBuilder.build();

                    event.reply("I found multiple items matching '" + itemName + "' — please choose the intended item from the menu below.")
                            .addActionRow(menu)
                            .setEphemeral(true)
                            .queue();
                    return;
                }
             }

            GePriceInfo gePriceInfo = gePriceService.fetchLatestPrice(itemId);
            if (gePriceInfo == null) {
                event.reply("❌ Could not fetch price for item: " + itemName).setEphemeral(true).queue();
                return;
            }

            // Format times and build a clear message including buy/sell and timestamps
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            NumberFormat nf = NumberFormat.getIntegerInstance();
            StringBuilder sb = new StringBuilder();
            String buyPriceStr = gePriceInfo.getBuyPrice() != 0 ? nf.format(gePriceInfo.getBuyPrice()) + " gp" : "n/a";
            String sellPriceStr = gePriceInfo.getSellPrice() != 0 ? nf.format(gePriceInfo.getSellPrice()) + " gp" : "n/a";

            sb.append("• Buy: **").append(buyPriceStr).append("** at ")
                    .append(gePriceInfo.getBuyPriceTime() != null ? gePriceInfo.getBuyPriceTime().format(fmt) : "n/a").append("\n");
            sb.append("• Sell: **").append(sellPriceStr).append("** at ")
                    .append(gePriceInfo.getSellPriceTime() != null ? gePriceInfo.getSellPriceTime().format(fmt) : "n/a");

            // Add GE-Tracker link for quick lookup
            sb.append("\n\n");
            sb.append("🔗 GE-Tracker: https://www.ge-tracker.com/item/").append(itemId);

            // Try to fetch an icon for the item and build an embed reply
            String iconUrl = gePriceService.fetchItemIconUrl(itemId);

            EmbedBuilder eb = new EmbedBuilder();
            eb.setTitle(itemName + " (ID: " + itemId + ")");
            eb.setDescription(sb.toString());
            if (iconUrl != null && !iconUrl.isEmpty()) {
                eb.setThumbnail(iconUrl);
            }

            event.replyEmbeds(eb.build()).queue();
        } catch (Exception e) {
            log.error("Error handling pricecheck command", e);
            event.reply("❌ An error occurred while processing your request.").setEphemeral(true).queue();
        }
    }

    @Override
    public void onStringSelectInteraction(@NotNull StringSelectInteractionEvent event) {
        try {
            String compId = event.getComponentId();
            if (!compId.startsWith(PRICECHECK_SELECT_PREFIX)) return; // not ours

            String userId = compId.substring(PRICECHECK_SELECT_PREFIX.length());
            if (!event.getUser().getId().equals(userId)) {
                event.reply("This selection is not for you.").setEphemeral(true).queue();
                return;
            }

            List<String> values = event.getValues();
            if (values.isEmpty()) {
                event.reply("No selection made.").setEphemeral(true).queue();
                return;
            }

            Integer itemId = Integer.parseInt(values.get(0));
            var itemOpt = itemRepository.findById(itemId);
            String itemName = itemOpt.map(Item::getItemName).orElse("Item " + itemId);

            GePriceInfo gePriceInfo = gePriceService.fetchLatestPrice(itemId);
            if (gePriceInfo == null) {
                event.reply("❌ Could not fetch price for item: " + itemName).setEphemeral(true).queue();
                return;
            }

            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            NumberFormat nf = NumberFormat.getIntegerInstance();

            StringBuilder sb = new StringBuilder();
            String buyPriceStr = gePriceInfo.getBuyPrice() != 0 ? nf.format(gePriceInfo.getBuyPrice()) + " gp" : "n/a";
            String sellPriceStr = gePriceInfo.getSellPrice() != 0 ? nf.format(gePriceInfo.getSellPrice()) + " gp" : "n/a";

            sb.append("• Buy: **").append(buyPriceStr).append("** at ")
                    .append(gePriceInfo.getBuyPriceTime() != null ? gePriceInfo.getBuyPriceTime().format(fmt) : "n/a").append("\n");
            sb.append("• Sell: **").append(sellPriceStr).append("** at ")
                    .append(gePriceInfo.getSellPriceTime() != null ? gePriceInfo.getSellPriceTime().format(fmt) : "n/a");

            sb.append("\n\n");
            sb.append("🔗 GE-Tracker: https://www.ge-tracker.com/item/").append(itemId);

            String iconUrl = gePriceService.fetchItemIconUrl(itemId);
            EmbedBuilder eb = new EmbedBuilder();
            eb.setTitle(itemName + " (ID: " + itemId + ")");
            eb.setDescription(sb.toString());
            if (iconUrl != null && !iconUrl.isEmpty()) eb.setThumbnail(iconUrl);

            event.replyEmbeds(eb.build()).setEphemeral(true).queue();
        } catch (Exception e) {
            log.error("Error handling select menu interaction", e);
            if (!event.isAcknowledged()) event.reply("❌ An error occurred while processing your selection.").setEphemeral(true).queue();
        }
    }

    private void handleAddPriceTarget(SlashCommandInteractionEvent event) {
        try {
            var itemNameOpt = event.getOption("itemname");
            if (itemNameOpt == null) {
                event.reply("❌ Item name is required.").setEphemeral(true).queue();
                return;
            }
            String itemName = itemNameOpt.getAsString();

            var targetPriceOpt = event.getOption("targetprice");
            if (targetPriceOpt == null) {
                event.reply("❌ Target price is required.").setEphemeral(true).queue();
                return;
            }
            long targetPrice = targetPriceOpt.getAsLong();
            NumberFormat nf = NumberFormat.getIntegerInstance();

            var targetTypeOpt = event.getOption("targettype");
            if (targetTypeOpt == null) {
                event.reply("❌ Target type is required.").setEphemeral(true).queue();
                return;
            }
            String targetTypeStr = targetTypeOpt.getAsString();

            var channelOpt = event.getOption("channel");
            if (channelOpt == null) {
                event.reply("❌ Channel is required.").setEphemeral(true).queue();
                return;
            }
            long discordChannelId = channelOpt.getAsChannel().getIdLong();

            // Find item by name
            var itemOpt = itemRepository.findByItemName(itemName.toLowerCase());
            if (itemOpt.isEmpty()) {
                event.reply("❌ Item '" + itemName + "' not found. Use `/listitems` to see available items (or search for a similar name).")
                        .setEphemeral(true).queue();
                return;
            }

            Item item = itemOpt.get();
			item.setActive(true);
			itemRepository.save(item);
            try {
                gePriceService.invalidateItemCache();
            } catch (Exception ignore) {
                log.warn("Failed to invalidate item cache after save: {}", ignore.getMessage());
            }
            PriceTarget.TargetType targetType = PriceTarget.TargetType.valueOf(targetTypeStr);

            PriceTarget priceTarget = PriceTarget.builder()
                    .item(item)
                    .targetPrice(targetPrice)
                    .targetType(targetType)
                    .discordChannelId(discordChannelId)
                    .build();

            priceTargetRepository.save(priceTarget);
            log.info("Added price target for item: {} (ID: {}), target: {}, type: {}", item.getItemName(), item.getId(), targetPrice, targetType);
            event.reply("✅ Added " + targetType + " price target of **" + nf.format(targetPrice) + "** for **" + item.getItemName() + "**")
                    .setEphemeral(true).queue();
        } catch (Exception e) {
            log.error("Error handling addpricetarget command", e);
            event.reply("❌ An error occurred while processing your request.").setEphemeral(true).queue();
        }
    }

    private void handleListPriceTargets(SlashCommandInteractionEvent event) {
        try {
            var itemNameOpt = event.getOption("itemname");
            if (itemNameOpt == null) {
                event.reply("❌ Item name is required.").setEphemeral(true).queue();
                return;
            }
            String itemName = itemNameOpt.getAsString();

            // Find item by name
            var itemOpt = itemRepository.findByItemName(itemName.toLowerCase());
            if (itemOpt.isEmpty()) {
                event.reply("❌ Item '" + itemName + "' is not being tracked.").setEphemeral(true).queue();
                return;
            }

            Item item = itemOpt.get();
            List<PriceTarget> targets = priceTargetRepository.findByItem(item);

            if (targets.isEmpty()) {
                event.reply("No price targets set for **" + item.getItemName() + "**").setEphemeral(true).queue();
                return;
            }

            NumberFormat nf = NumberFormat.getIntegerInstance();
            StringBuilder response = new StringBuilder("**Price Targets for ").append(item.getItemName()).append(":**\n");
            for (PriceTarget target : targets) {
                response.append("• ").append(target.getTargetType()).append(" at **").append(nf.format(target.getTargetPrice())).append("** (Channel: <#").append(target.getDiscordChannelId()).append(">)\n");
            }

            event.reply(response.toString()).setEphemeral(true).queue();
        } catch (Exception e) {
            log.error("Error handling listpricetargets command", e);
            event.reply("❌ An error occurred while processing your request.").setEphemeral(true).queue();
        }
    }

    private void handleRemovePriceTarget(SlashCommandInteractionEvent event) {
        try {
            var itemNameOpt = event.getOption("itemname");
            if (itemNameOpt == null) {
                event.reply("❌ Item name is required.").setEphemeral(true).queue();
                return;
            }
            String itemName = itemNameOpt.getAsString();

            var targetPriceOpt = event.getOption("targetprice");
            if (targetPriceOpt == null) {
                event.reply("❌ Target price is required.").setEphemeral(true).queue();
                return;
            }
            long targetPrice = targetPriceOpt.getAsLong();
            NumberFormat nf = NumberFormat.getIntegerInstance();

            var targetTypeOpt = event.getOption("targettype");
            if (targetTypeOpt == null) {
                event.reply("❌ Target type is required.").setEphemeral(true).queue();
                return;
            }
            String targetTypeStr = targetTypeOpt.getAsString();

            // Find item by name
            var itemOpt = itemRepository.findByItemName(itemName.toLowerCase());
            if (itemOpt.isEmpty()) {
                event.reply("❌ Item '" + itemName + "' is not being tracked.").setEphemeral(true).queue();
                return;
            }

            Item item = itemOpt.get();
            PriceTarget.TargetType targetType = PriceTarget.TargetType.valueOf(targetTypeStr);

            Long deletedCount = priceTargetRepository.deleteByItemAndTargetPriceAndTargetType(item, targetPrice, targetType);

            if (deletedCount == 0) {
                event.reply("Price target not found.").setEphemeral(true).queue();
                return;
            }

            log.info("Removed price target for item: {} (ID: {}), target: {}, type: {}", item.getItemName(), item.getId(), targetPrice, targetType);
            event.reply("✅ Removed " + targetType + " price target of **" + nf.format(targetPrice) + "** for **" + item.getItemName() + "**")
                    .setEphemeral(true).queue();
        } catch (Exception e) {
            log.error("Error handling removepricetarget command", e);
            event.reply("❌ An error occurred while processing your request.").setEphemeral(true).queue();
        }
    }
}
