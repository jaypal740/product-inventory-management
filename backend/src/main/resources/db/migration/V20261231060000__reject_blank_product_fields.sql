ALTER TABLE product
    ADD CONSTRAINT product_sku_not_blank CHECK (sku ~ '[^[:space:]]'),
    ADD CONSTRAINT product_name_not_blank CHECK (name ~ '[^[:space:]]'),
    ADD CONSTRAINT product_category_not_blank CHECK (category ~ '[^[:space:]]');
