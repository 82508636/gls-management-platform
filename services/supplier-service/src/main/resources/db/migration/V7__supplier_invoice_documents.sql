ALTER TABLE supplier_invoices ADD COLUMN document_name VARCHAR(255);
ALTER TABLE supplier_invoices ADD COLUMN document_type_mime VARCHAR(50);
ALTER TABLE supplier_invoices ADD COLUMN document_content BYTEA;
