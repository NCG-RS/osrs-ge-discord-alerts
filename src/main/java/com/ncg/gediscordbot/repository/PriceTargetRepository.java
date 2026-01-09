package com.ncg.gediscordbot.repository;

import com.ncg.gediscordbot.entity.Item;
import com.ncg.gediscordbot.entity.PriceTarget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PriceTargetRepository extends JpaRepository<PriceTarget, Long> {
    /**
     * Find all price targets for a specific item
     */
    List<PriceTarget> findByItem(Item item);

    /**
     * Find all price targets of a specific type (HIGH or LOW)
     */
    List<PriceTarget> findByTargetType(PriceTarget.TargetType targetType);

    /**
     * Find all price targets for a specific item and target type
     */
    List<PriceTarget> findByItemAndTargetType(Item item, PriceTarget.TargetType targetType);

    /**
     * Find all price targets for a specific Discord channel
     */
    List<PriceTarget> findByDiscordChannelId(Long discordChannelId);

    /**
     * Find all price targets (for checking during scheduler runs)
     */
    List<PriceTarget> findAll();

    /**
     * Delete all price targets for a specific item
     */
    void deleteByItem(Item item);

    /**
     * Delete a specific price target by item and target price and type
     */
    Long deleteByItemAndTargetPriceAndTargetType(Item item, Long targetPrice, PriceTarget.TargetType targetType);
}

