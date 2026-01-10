package com.ncg.gediscordbot.service;

import com.ncg.gediscordbot.entity.Item;
import com.ncg.gediscordbot.repository.ItemRepository;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;

/**
 * Service for loading item IDs from the OSRS Wiki HTML file
 */
@Service
@Slf4j
public class ItemLoaderService {

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private GEPriceService gePriceService;

    /**
     * Load items from the HTML file on application startup
     */
    @EventListener(ApplicationReadyEvent.class)
    public void loadItemsFromHtml() {
        try {
            log.info("Loading items from HTML file...");

            // Read the HTML file from resources
            ClassPathResource resource = new ClassPathResource("Item IDs - OSRS Wiki.html");
            InputStream inputStream = resource.getInputStream();

            // Parse the HTML
            Document doc = Jsoup.parse(inputStream, "UTF-8", "");

            // Find all table rows
            Elements rows = doc.select("table tbody tr");

            int loadedCount = 0;
            int skippedCount = 0;

            for (Element row : rows) {
                Elements cells = row.select("td");

                if (cells.size() < 2) {
                    continue;
                }

                // First cell contains the item name (inside an anchor tag)
                Element nameCell = cells.get(0);
                Element nameLink = nameCell.selectFirst("a");
                if (nameLink == null) {
                    continue;
                }
                String itemName = nameLink.text().trim();

                // Second cell contains the item ID (could be in an anchor tag or plain text)
                Element idCell = cells.get(1);
                String idText = null;

                Element idLink = idCell.selectFirst("a");
                if (idLink != null) {
                    idText = idLink.text().trim();
                } else {
                    // Try plain text if no anchor tag
                    idText = idCell.text().trim();
                }

                // Parse the ID as integer (skip if it contains letters)
                try {
                    int itemId = Integer.parseInt(idText);

                    // Check if item already exists
                    if (itemRepository.findById(itemId).isEmpty()) {
                        Item item = Item.builder()
                                .id(itemId)
                                .itemName(itemName.toLowerCase())
                                .build();

                        itemRepository.save(item);
                        loadedCount++;

                        if (loadedCount % 500 == 0) {
                            log.debug("Loaded {} items so far...", loadedCount);
                        }
                    }
                } catch (NumberFormatException e) {
                    // Skip items with non-numeric IDs (they contain letters)
                    skippedCount++;
                    log.trace("Skipping item '{}' with non-numeric ID '{}'", itemName, idText);
                }
            }

            log.info("Item loading complete. Loaded: {}, Skipped (non-numeric IDs): {}", loadedCount, skippedCount);

            // Invalidate the item cache so any in-memory cache will be refreshed
            try {
                gePriceService.invalidateItemCache();
            } catch (Exception e) {
                log.warn("Could not invalidate item cache after loading: {}", e.getMessage());
            }

        } catch (Exception e) {
            log.error("Error loading items from HTML file", e);
        }
    }
}
