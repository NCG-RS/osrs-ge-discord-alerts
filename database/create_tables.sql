-- =====================================================
-- OSRS GE Discord Bot - PostgreSQL Database Schema
-- =====================================================
-- This script creates the necessary tables for the Discord bot
-- Run this script in your PostgreSQL database before starting the application

-- Drop tables if they exist (optional - comment out if you want to preserve existing data)
-- DROP TABLE IF EXISTS price_targets CASCADE;
-- DROP TABLE IF EXISTS items CASCADE;

-- =====================================================
-- ITEMS TABLE
-- =====================================================
-- Stores all OSRS items loaded from the wiki HTML file
CREATE TABLE IF NOT EXISTS items (
    id INTEGER PRIMARY KEY,
    item_name VARCHAR(255) NOT NULL,
    wiki_url VARCHAR(500)
);

COMMENT ON TABLE items IS 'Stores OSRS items loaded from the wiki HTML file';
COMMENT ON COLUMN items.id IS  'The OSRS item ID (unique, from wiki)';
COMMENT ON COLUMN items.item_name IS 'The OSRS item name';

-- Create index on item_id for faster lookups
CREATE INDEX IF NOT EXISTS idx_items_item_id ON items(item_id);

-- Create index on item_name for faster case-insensitive searches
CREATE INDEX IF NOT EXISTS idx_items_item_name ON items(LOWER(item_name));

-- =====================================================
-- PRICE_TARGETS TABLE
-- =====================================================
-- Stores price targets set by users
CREATE TABLE IF NOT EXISTS price_targets (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL REFERENCES items(id) ON DELETE CASCADE,
    target_price BIGINT NOT NULL,
    target_type VARCHAR(10) NOT NULL CHECK (target_type IN ('HIGH', 'LOW')),
    discord_channel_id BIGINT NOT NULL,
    created_at BIGINT NOT NULL
);

COMMENT ON TABLE price_targets IS 'Stores price targets for items to monitor';
COMMENT ON COLUMN price_targets.id IS 'Auto-generated primary key';
COMMENT ON COLUMN price_targets.item_id IS 'Foreign key reference to items table';
COMMENT ON COLUMN price_targets.target_price IS 'The price threshold to trigger an alert';
COMMENT ON COLUMN price_targets.target_type IS 'Either HIGH (price >= target) or LOW (price <= target)';
COMMENT ON COLUMN price_targets.discord_channel_id IS 'The Discord channel ID where alerts will be sent';
COMMENT ON COLUMN price_targets.created_at IS 'Timestamp when the target was created (milliseconds)';

-- Create indexes for efficient querying
CREATE INDEX IF NOT EXISTS idx_price_targets_item_id ON price_targets(item_id);
CREATE INDEX IF NOT EXISTS idx_price_targets_target_type ON price_targets(target_type);
CREATE INDEX IF NOT EXISTS idx_price_targets_discord_channel_id ON price_targets(discord_channel_id);
CREATE INDEX IF NOT EXISTS idx_price_targets_item_target_type ON price_targets(item_id, target_type);

-- =====================================================
-- SAMPLE QUERIES FOR TESTING
-- =====================================================
-- View all items
-- SELECT * FROM items LIMIT 10;

-- View all price targets
-- SELECT pt.*, i.item_name FROM price_targets pt JOIN items i ON pt.item_id = i.id;

-- Find a specific item
-- SELECT * FROM items WHERE LOWER(item_name) = LOWER('Sanguinesti staff#Uncharged');

-- Count total items loaded
-- SELECT COUNT(*) as total_items FROM items;

-- Count total price targets
-- SELECT COUNT(*) as total_targets FROM price_targets;

