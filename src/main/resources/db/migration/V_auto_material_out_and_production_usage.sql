-- Migration: Auto Material Out Deduction, Order Shortage Tracking & Production Usage
-- Note: DatabaseMigrationConfig also applies these idempotently on application startup.

-- 1. Link order_items to products (nullable for backward compatibility)
ALTER TABLE order_items ADD COLUMN product_id BIGINT NULL;
CREATE INDEX idx_order_item_product ON order_items (product_id);

-- 2. Optional inventory classification metadata on products
ALTER TABLE products ADD COLUMN item_type VARCHAR(30) NULL;
ALTER TABLE products ADD COLUMN unit VARCHAR(30) NULL;

-- 3. Add source & order traceability fields to material_out
ALTER TABLE material_out ADD COLUMN source_type VARCHAR(40) NOT NULL DEFAULT 'MANUAL_SCM';
ALTER TABLE material_out ADD COLUMN auto_deducted BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE material_out ADD COLUMN reference_order_id BIGINT NULL;
ALTER TABLE material_out ADD COLUMN reference_order_number VARCHAR(64) NULL;
ALTER TABLE material_out ADD COLUMN reference_order_item_id BIGINT NULL;
ALTER TABLE material_out ADD COLUMN idempotency_key VARCHAR(100) NULL;
CREATE INDEX idx_material_out_order ON material_out (reference_order_id);
CREATE INDEX idx_material_out_order_item ON material_out (reference_order_item_id);
CREATE INDEX idx_material_out_source_type ON material_out (source_type);
ALTER TABLE material_out ADD CONSTRAINT uk_material_out_idempotency_key UNIQUE (idempotency_key);

-- 4. Order stock requirements & shortage tracking table
CREATE TABLE IF NOT EXISTS order_stock_requirements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    order_number VARCHAR(64) NOT NULL,
    order_item_id BIGINT NOT NULL,
    product_id BIGINT NULL,
    product_details VARCHAR(500) NOT NULL,
    required_quantity INT NOT NULL,
    available_at_check INT NOT NULL DEFAULT 0,
    deducted_quantity INT NOT NULL DEFAULT 0,
    shortage_quantity INT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL,
    last_material_out_id BIGINT NULL,
    resolved_at DATETIME NULL,
    resolved_by_email VARCHAR(255) NULL,
    notes TEXT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    UNIQUE KEY uk_osr_order_item (order_item_id),
    INDEX idx_osr_order (order_id),
    INDEX idx_osr_product (product_id),
    INDEX idx_osr_status (status),
    CONSTRAINT fk_osr_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CONSTRAINT fk_osr_product FOREIGN KEY (product_id) REFERENCES products(id)
);
