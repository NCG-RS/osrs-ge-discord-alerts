package com.ncg.gediscordbot.repository;

import com.ncg.gediscordbot.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ItemRepository extends JpaRepository<Item, Long> {
    Optional<Item> findById(Integer itemId);
    Optional<Item> findByItemName(String itemName);
}
