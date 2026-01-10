package com.ncg.gediscordbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ncg.gediscordbot.model.GePriceInfo;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.TimeZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import com.ncg.gediscordbot.repository.ItemRepository;
import com.ncg.gediscordbot.entity.Item;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;

/**
 * Service for fetching prices from the OSRS Grand Exchange API
 */
@Service
@Slf4j
public class GEPriceService {

    private static final String GE_API_URL = "https://prices.runescape.wiki/api/v1/osrs/latest";
    private static final String GE_PRICE_API_URL = "https://prices.runescape.wiki/api/v1/osrs/timeseries";
    private static final String WIKI_SEARCH_API = "https://runescape.wiki/api.php";
    private static final String RUNESCAPE_ITEM_DB = "https://secure.runescape.com/m=itemdb_oldschool/api/catalogue/detail.json?item=";

    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final ItemRepository itemRepository;

    // Caffeine cache for item list
    private final Cache<String, List<Item>> itemListCache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofHours(1))
            .maximumSize(1)
            .build();

    private List<Item> getCachedItems() {
        return itemListCache.get("all", k -> {
            List<Item> all = itemRepository.findAll();
            log.debug("Loaded {} items into Caffeine cache", all.size());
            return new ArrayList<>(all);
        });
    }

    public GEPriceService(WebClient webClient, ItemRepository itemRepository) {
        this.webClient = webClient;
        this.objectMapper = new ObjectMapper();
        this.itemRepository = itemRepository;
    }

    /**
     * Perform a GET request and return the response body as String, retrying transient failures.
     * Returns null on repeated failures.
     */
    private String getStringResponseWithRetries(String url, int maxAttempts, long initialBackoffMillis) {
        int attempt = 1;
        long backoff = initialBackoffMillis;
        while (attempt <= maxAttempts) {
            try {
                log.debug("HTTP GET attempt {}/{} for URL: {}", attempt, maxAttempts, url);
                String response = webClient.get()
                        .uri(url)
                        .retrieve()
                        .bodyToMono(String.class)
                        .block();
                return response;
            } catch (Exception e) {
                // Check for transient network exceptions and retry when appropriate
                boolean transientErr = isTransientNetworkError(e);
                log.warn("HTTP request attempt {}/{} failed for URL: {} - {}", attempt, maxAttempts, url, e.getMessage());
                if (!transientErr) {
                    log.debug("Non-transient error encountered; not retrying: {}", e.toString());
                    return null;
                }
                if (attempt == maxAttempts) {
                    log.error("All {} attempts failed for URL: {}", maxAttempts, url);
                    return null;
                }
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                backoff *= 2; // exponential backoff
                attempt++;
            }
        }
        return null;
    }

    private boolean isTransientNetworkError(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof WebClientRequestException) return true;
            if (cur instanceof java.net.SocketException) return true;
            if (cur instanceof java.io.IOException) return true;
            cur = cur.getCause();
        }
        return false;
    }

    /**
     * Fetch the latest price for an item from the OSRS GE API
     *
     * @param itemId The item ID from OSRS
     * @return The price as a Long, or null if not found
     */
    public GePriceInfo fetchLatestPrice(Integer itemId) {
        try {
			GePriceInfo gePriceInfo = new GePriceInfo();
			String url = GE_API_URL + "?id=" + itemId;
			log.debug("Fetching price for item {} from URL: {}", itemId, url);
			String response = getStringResponseWithRetries(url, 3, 500);

             if (response == null) {
                 log.warn("No response from GE API for item {}", itemId);
                 return null;
             }

             JsonNode jsonNode = objectMapper.readTree(response);
             JsonNode data = jsonNode.get("data");

             if (data == null || !data.has(String.valueOf(itemId))) {
                 log.warn("Item {} not found in GE API response", itemId);
                 return null;
             }

             JsonNode itemData = data.get(String.valueOf(itemId));
             JsonNode highPriceNode = itemData.get("high");

             if (highPriceNode == null || highPriceNode.isNull()) {
                 log.warn("No sell price data found for item {}", itemId);
             } else {
 				gePriceInfo.setSellPrice(highPriceNode.asInt());
 			}
 			JsonNode highTimeNode = itemData.get("highTime");

 			if (gePriceInfo.getSellPrice() != 0 && highTimeNode != null && !highTimeNode.isNull()) {
 				long ts = highTimeNode.asLong();
 				gePriceInfo.setSellPriceTime(epochToLocalDateTime(ts));
 			}
 			JsonNode lowPriceNode = itemData.get("low");

 			if (lowPriceNode == null || lowPriceNode.isNull()) {
 				log.warn("No buy price data found for item {}", itemId);
 			} else {
 				gePriceInfo.setBuyPrice(lowPriceNode.asInt());
 			}
 			JsonNode lowTimeNode = itemData.get("lowTime");

 			// FIX: check lowTimeNode (not lowPriceNode) for null before using
 			if (gePriceInfo.getBuyPrice() != 0 && lowTimeNode != null && !lowTimeNode.isNull()) {
 				long ts = lowTimeNode.asLong();
 				gePriceInfo.setBuyPriceTime(epochToLocalDateTime(ts));
 			}
             log.debug("Fetched price for item {}: {}", itemId, gePriceInfo);
             return gePriceInfo ;

         } catch (Exception e) {
             log.error("Error fetching price for item {}: {}", itemId, e.getMessage(), e);
             return null;
         }
     }

    /**
     * Convert an epoch value to LocalDateTime. The API sometimes returns seconds (e.g. 1767921607)
     * and sometimes milliseconds; detect by magnitude.
     */
    private LocalDateTime epochToLocalDateTime(long epoch) {
        // If epoch looks like seconds (less than 1e12) treat as seconds, otherwise milliseconds
        if (Math.abs(epoch) < 1_000_000_000_000L) {
            return LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), TimeZone.getDefault().toZoneId());
        } else {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(epoch), TimeZone.getDefault().toZoneId());
        }
    }

    /**
     * Fetch the latest price asynchronously
     *
     * @param itemId The item ID from OSRS
     * @return A Mono containing the price
     */
    public Mono<Long> fetchLatestPriceAsync(Integer itemId) {
        return webClient.get()
                .uri(GE_API_URL + "?id=" + itemId)
                .retrieve()
                .bodyToMono(String.class)
                .map(response -> {
                    try {
                        JsonNode jsonNode = objectMapper.readTree(response);
                        JsonNode data = jsonNode.get("data");

                        if (data == null || !data.has(String.valueOf(itemId))) {
                            log.warn("Item {} not found in GE API response", itemId);
                            return null;
                        }

                        JsonNode itemData = data.get(String.valueOf(itemId));
                        JsonNode priceNode = itemData.get("high");

                        if (priceNode == null || priceNode.isNull()) {
                            log.warn("No price data found for item {}", itemId);
                            return null;
                        }

                        return priceNode.asLong();
                    } catch (Exception e) {
                        log.error("Error parsing GE API response for item {}: {}", itemId, e.getMessage(), e);
                        return null;
                    }
                })
                .onErrorResume(error -> {
                    log.error("Error fetching price asynchronously for item {}: {}", itemId, error.getMessage());
                    return Mono.empty();
                });
    }

    /**
     * Fetch the item ID by item name from the local DB (exact or fuzzy).
     *
     * @param itemName The name of the item to search for
     * @return The item ID, or null if not found
     */
    public Integer fetchItemIdByName(String itemName) {
        try {
            if (itemName == null || itemName.isBlank()) return null;

            // Try exact DB lookup first (stored names are lower-case in this app)
            var itemOpt = itemRepository.findByItemName(itemName.toLowerCase());
            if (itemOpt.isPresent()) {
                return itemOpt.get().getId();
            }

            // Fallback: fuzzy search the DB for similar names and return the best match
            List<ItemMatch> candidates = searchItemByName(itemName, 1);
            if (candidates.isEmpty()) {
                log.warn("Item '{}' not found in local DB mapping", itemName);
                return null;
            }

            return candidates.get(0).getId();

        } catch (Exception e) {
            log.error("Error fetching item ID for item name '{}': {}", itemName, e.getMessage(), e);
            return null;
        }
    }

     /**
      * Fetch an icon URL (prefer large) for an item from the Old School RuneScape item DB.
      * Returns null if not available.
      */
     public String fetchItemIconUrl(Integer itemId) {
         try {
            String url = RUNESCAPE_ITEM_DB + itemId;
            String response = getStringResponseWithRetries(url, 3, 500);

             if (response == null) {
                 log.warn("No response from rune item DB for item {}", itemId);
                 return null;
             }

             JsonNode root = objectMapper.readTree(response);
             JsonNode itemNode = root.get("item");
             if (itemNode == null || itemNode.isNull()) return null;

             JsonNode iconLarge = itemNode.get("icon_large");
             if (iconLarge != null && !iconLarge.isNull() && !iconLarge.asText().isEmpty()) {
                 return iconLarge.asText();
             }

             JsonNode icon = itemNode.get("icon");
             if (icon != null && !icon.isNull() && !icon.asText().isEmpty()) {
                 return icon.asText();
             }

             return null;
         } catch (Exception e) {
             log.error("Error fetching icon for item {}: {}", itemId, e.getMessage());
             return null;
         }
     }

     /**
      * Simple DTO for search results
      */
     public static class ItemMatch {
         private final Integer id;
         private final String name;
         private final int distance;

         public ItemMatch(Integer id, String name, int distance) {
             this.id = id;
             this.name = name;
             this.distance = distance;
         }

         public Integer getId() { return id; }
         public String getName() { return name; }
         public int getDistance() { return distance; }
     }

     private String normalizeName(String s) {
         if (s == null) return "";
         String lower = s.toLowerCase(Locale.ROOT);
         // Remove common punctuation that users may omit or write differently
         // Keep alphanumerics and parentheses and spaces
         String cleaned = lower.replaceAll("[#\\[\\]\",.!?\\/:;\\\\]|\\u00A0", "");
         cleaned = cleaned.replaceAll("[^a-z0-9() ]+", "");
         cleaned = cleaned.replaceAll("\\s+", " ").trim();
         return cleaned;
     }

     private int levenshteinDistance(String a, String b) {
         if (a == null) a = "";
         if (b == null) b = "";
         int n = a.length();
         int m = b.length();
         if (n == 0) return m;
         if (m == 0) return n;
         int[] prev = new int[m + 1];
         int[] cur = new int[m + 1];
         for (int j = 0; j <= m; j++) prev[j] = j;
         for (int i = 1; i <= n; i++) {
             cur[0] = i;
             char ai = a.charAt(i - 1);
             for (int j = 1; j <= m; j++) {
                 int cost = (ai == b.charAt(j - 1)) ? 0 : 1;
                 cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
             }
             int[] tmp = prev; prev = cur; cur = tmp;
         }
         return prev[m];
     }

     /**
      * Search the local DB for similar item names. Returns up to maxResults matches sorted by similarity.
      */
     public List<ItemMatch> searchItemByName(String query, int maxResults) {
         try {
             if (query == null || query.isBlank()) return List.of();

             String qnorm = normalizeName(query);

             List<ItemMatch> matches = new ArrayList<>();

             List<Item> cachedItems = getCachedItems();

             for (Item dbItem : cachedItems) {
                 String name = dbItem.getItemName();
                 String nname = normalizeName(name);

                 // Exact normalized match
                 if (nname.equals(qnorm)) {
                     matches.add(new ItemMatch(dbItem.getId(), name, 0));
                     continue;
                 }

                 // substring containment (preferred)
                 if (nname.contains(qnorm) || qnorm.contains(nname)) {
                     int dist = levenshteinDistance(nname, qnorm);
                     matches.add(new ItemMatch(dbItem.getId(), name, dist));
                     continue;
                 }

                 // compute distance and add if reasonably close
                 int dist = levenshteinDistance(nname, qnorm);
                 int thresh = Math.max(1, Math.min(5, qnorm.length() / 4)); // adaptive threshold
                 if (dist <= thresh) {
                     matches.add(new ItemMatch(dbItem.getId(), name, dist));
                 }
             }

             // Sort: exact (distance 0) first, then lower distance, then name length diff
             return matches.stream()
                     .sorted(Comparator.comparingInt(ItemMatch::getDistance)
                             .thenComparing(m -> Math.abs(normalizeName(m.getName()).length() - qnorm.length())))
                     .limit(maxResults)
				 .toList();
         } catch (Exception e) {
             log.error("Error searching DB mapping for '{}': {}", query, e.getMessage(), e);
             return List.of();
         }
     }
	 public void invalidateItemCache() {
		 itemListCache.invalidateAll();
		 log.debug("Invalidated Caffeine item cache");
}

 }
