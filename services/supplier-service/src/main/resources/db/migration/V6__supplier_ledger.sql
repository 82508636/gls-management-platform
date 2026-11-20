CREATE TABLE supplier_invoices (
 id UUID PRIMARY KEY, supplier_id UUID NOT NULL REFERENCES suppliers(id), reference VARCHAR(100) NOT NULL,
 document_type VARCHAR(40) NOT NULL, document_date DATE NOT NULL, due_date DATE NOT NULL,
 total NUMERIC(14,2) NOT NULL CHECK(total>0), created_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_by VARCHAR(255) NOT NULL,
 UNIQUE(supplier_id,reference)
);
CREATE TABLE supplier_payments (
 id UUID PRIMARY KEY, supplier_id UUID NOT NULL REFERENCES suppliers(id), receipt_number VARCHAR(100), payment_date DATE NOT NULL,
 method VARCHAR(50) NOT NULL, bank VARCHAR(200) NOT NULL DEFAULT '', notes VARCHAR(2000) NOT NULL DEFAULT '',
 total NUMERIC(14,2) NOT NULL CHECK(total>0), created_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_by VARCHAR(255) NOT NULL
);
CREATE TABLE supplier_payment_allocations (
 payment_id UUID NOT NULL REFERENCES supplier_payments(id), invoice_id UUID NOT NULL REFERENCES supplier_invoices(id),
 amount NUMERIC(14,2) NOT NULL CHECK(amount>0), PRIMARY KEY(payment_id,invoice_id)
);
CREATE INDEX supplier_invoice_supplier_idx ON supplier_invoices(supplier_id,document_date);
CREATE INDEX supplier_payment_supplier_idx ON supplier_payments(supplier_id,payment_date);
