-- Create the items table
CREATE TABLE IF NOT EXISTS items (
    id INTEGER PRIMARY KEY,
    item_name VARCHAR(255) NOT NULL
);

-- Create index on id for faster lookups (id is the OSRS item id)
CREATE INDEX IF NOT EXISTS idx_items_id ON items(id);

-- Create index on item_name for faster case-insensitive searches
CREATE INDEX IF NOT EXISTS idx_items_item_name ON items(item_name);

-- Create the price_targets table
CREATE TABLE IF NOT EXISTS price_targets (
    id BIGSERIAL PRIMARY KEY,
    item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,
    target_price BIGINT NOT NULL,
    target_type VARCHAR(10) NOT NULL,
    discord_channel_id BIGINT NOT NULL,
    created_at BIGINT NOT NULL
);

-- Create indexes for efficient querying
CREATE INDEX IF NOT EXISTS idx_price_targets_item_id ON price_targets(item_id);
CREATE INDEX IF NOT EXISTS idx_price_targets_target_type ON price_targets(target_type);
CREATE INDEX IF NOT EXISTS idx_price_targets_discord_channel_id ON price_targets(discord_channel_id);
CREATE INDEX IF NOT EXISTS idx_price_targets_item_target_type ON price_targets(item_id, target_type);
