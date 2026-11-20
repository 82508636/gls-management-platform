ALTER TABLE supplier_categories ADD COLUMN color VARCHAR(7) NOT NULL DEFAULT '#1f5a85'
    CHECK (color ~ '^#[0-9a-fA-F]{6}$');

-- Initial catalogue supplied by the user. Preserve existing categories and references.
-- The repeated "Outros" in the reference is represented once.
INSERT INTO supplier_categories (id, designation, active, color, version,
    created_at, created_by, updated_at, updated_by)
SELECT gen_random_uuid(), designation, true, color, 0,
    CURRENT_TIMESTAMP, 'migration:V4', CURRENT_TIMESTAMP, 'migration:V4'
FROM (VALUES
    ('Telemóvel/Internet', '#1f5a85'),
    ('Subcontratos de transportes', '#fff176'),
    ('Seguradoras', '#62cdf5'),
    ('Restaurantes', '#c43c00'),
    ('Rendas', '#1f5a85'),
    ('Publicidade', '#1f5a85'),
    ('Postos Combustível', '#ff5b00'),
    ('Outros', '#2c3e50'),
    ('Oficinas e Mecânicos', '#ffa500'),
    ('Multas', '#1f5a85'),
    ('Material de Escritório', '#a45bbf'),
    ('Lojas Peças Auto', '#ffeb3b'),
    ('Limpeza/Prod. Limpeza', '#1f5a85'),
    ('Informática e Consumíveis', '#a45bbf'),
    ('Impostos', '#1f5a85'),
    ('Contabilidade/Honorários', '#1f5a85'),
    ('Consumíveis', '#1f5a85'),
    ('Centro Inspeções', '#24b3da'),
    ('Autoestradas e Portagens', '#19bca5'),
    ('Água', '#1f5a85')
) AS initial_categories(designation, color)
ON CONFLICT DO NOTHING;
