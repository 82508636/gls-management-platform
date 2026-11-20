INSERT INTO supplier_categories(id,designation,active,created_at,created_by,updated_at,updated_by)
VALUES ('11111111-1111-4111-8111-111111111111','Categoria teste',true,now(),'teste',now(),'teste');
INSERT INTO suppliers(id,code,category_id,vat_country,vat_number,data,created_at,created_by,updated_at,updated_by)
VALUES ('22222222-2222-4222-8222-222222222222',nextval('supplier_code_seq'),'11111111-1111-4111-8111-111111111111','PT','500000000',
        '{"billingAgency":"LTFT","authorizedAgencies":["LTFT"],"shortName":"Fornecedor teste"}',now(),'teste',now(),'teste');
INSERT INTO additional_fees(id,code,configuration,created_at,created_by,updated_at,updated_by)
VALUES ('33333333-3333-4333-8333-333333333333','TESTE','{"internalName":"Taxa teste"}',now(),'teste',now(),'teste');
INSERT INTO supplier_addresses(id,supplier_id,designation,address_type,street,postal_code,locality,country,created_by,updated_by)
VALUES ('44444444-4444-4444-8444-444444444444','22222222-2222-4222-8222-222222222222','Sede','BILLING','Rua teste','4000-001','Porto','PT','teste','teste');
INSERT INTO supplier_certificates(id,supplier_id,certificate_type,document_name,document_type,document_content,created_by,updated_by)
VALUES ('55555555-5555-4555-8555-555555555555','22222222-2222-4222-8222-222222222222','Seguro','seguro.pdf','application/pdf',decode('255044462d7465737465','hex'),'teste','teste');
INSERT INTO supplier_certificate_history(id,certificate_id,version,action,changed_by,details)
VALUES ('66666666-6666-4666-8666-666666666666','55555555-5555-4555-8555-555555555555',0,'CREATE','teste','{"ok":true}');
INSERT INTO supplier_invoices(id,supplier_id,reference,document_type,document_date,due_date,total,created_by,document_name,document_type_mime,document_content)
VALUES ('77777777-7777-4777-8777-777777777777','22222222-2222-4222-8222-222222222222','FT-TESTE','INVOICE','2026-11-01','2026-11-30',25.00,'teste','fatura.pdf','application/pdf',decode('255044462d666174757261','hex'));
INSERT INTO supplier_payments(id,supplier_id,payment_date,method,total,created_by)
VALUES ('88888888-8888-4888-8888-888888888888','22222222-2222-4222-8222-222222222222','2026-11-02','TRANSFER',10.00,'teste');
INSERT INTO supplier_payment_allocations(payment_id,invoice_id,amount)
VALUES ('88888888-8888-4888-8888-888888888888','77777777-7777-4777-8777-777777777777',10.00);
INSERT INTO supplier_documents(id,supplier_id,designation,category,filename,content,expected_size,completed,created_by)
VALUES ('99999999-9999-4999-8999-999999999999','22222222-2222-4222-8222-222222222222','Contrato','CONTRACT','contrato.pdf',decode('25504446','hex'),4,true,'teste');
