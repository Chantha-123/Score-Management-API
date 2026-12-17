-- Business / sub-business code values from "02 ITD Business & Loan User (2).xlsx".
-- Business values belong to the shared "Business Type" code. Each business has
-- its own code named "Sub-Business Type - <business value>" as required by the
-- client API. Loan Use entries in the workbook are intentionally not included.
-- Safe to rerun: existing codes and values are skipped.

START TRANSACTION;

-- Correct names loaded by the first version of this script (ids are kept, so clients keep their values).
UPDATE m_code_value v JOIN m_code c ON c.id = v.code_id
SET v.code_value = 'Household - Family'
WHERE c.code_name = 'Business Type' AND v.code_value = 'Household -Family';

UPDATE m_code SET code_name = 'Sub-Business Type - Household - Family'
WHERE code_name = 'Sub-Business Type - Household -Family';

UPDATE m_code_value v JOIN m_code c ON c.id = v.code_id
SET v.code_value = CASE v.code_value
        WHEN 'Family Consumtions' THEN 'Family Consumptions'
        WHEN 'Other Family Consumtions' THEN 'Other Family Consumptions'
        WHEN 'Vehicle  Repairing' THEN 'Vehicle Repairing'
        ELSE 'Other Service'
    END
WHERE c.code_name IN ('Sub-Business Type - Household - Family', 'Sub-Business Type - Service')
  AND v.code_value IN ('Family Consumtions', 'Other Family Consumtions', 'Vehicle  Repairing', 'Other service');

INSERT INTO m_code (code_name, is_system_defined)
SELECT 'Business Type', TRUE
WHERE NOT EXISTS (SELECT 1 FROM m_code WHERE code_name = 'Business Type');

INSERT INTO m_code_value
    (code_id, code_value, code_description, order_position, is_active, is_mandatory)
SELECT c.id, v.code_value, v.code_description, v.order_position, TRUE, FALSE
FROM m_code c
JOIN (
    SELECT 'Agricultures' AS code_value, 'កសិកម្ម' AS code_description, 1 AS order_position
    UNION ALL SELECT 'Construction', 'សំណង់', 2
    UNION ALL SELECT 'Household - Family', 'គ្រួសារ', 3
    UNION ALL SELECT 'Service', 'សេវាកម្ម', 4
    UNION ALL SELECT 'Trade and Commerce', 'ពាណិជ្ជកម្ម​ & ជំនួញ', 5
    UNION ALL SELECT 'Transportation', 'ការដឹកជញ្ជួន', 6
    UNION ALL SELECT 'Other Categories', 'ប្រភេទផ្សេងទៀត', 7
) v ON 1 = 1
WHERE c.code_name = 'Business Type'
  AND NOT EXISTS (
      SELECT 1
      FROM m_code_value existing
      WHERE existing.code_id = c.id
        AND existing.code_value = v.code_value
  );

INSERT INTO m_code (code_name, is_system_defined)
SELECT CONCAT('Sub-Business Type - ', b.code_value), TRUE
FROM (
    SELECT 'Agricultures' AS code_value
    UNION ALL SELECT 'Construction'
    UNION ALL SELECT 'Household - Family'
    UNION ALL SELECT 'Service'
    UNION ALL SELECT 'Trade and Commerce'
    UNION ALL SELECT 'Transportation'
    UNION ALL SELECT 'Other Categories'
) b
WHERE NOT EXISTS (
    SELECT 1
    FROM m_code existing
    WHERE existing.code_name = CONCAT('Sub-Business Type - ', b.code_value)
);

INSERT INTO m_code_value
    (code_id, code_value, code_description, order_position, is_active, is_mandatory)
SELECT sub_code.id, v.sub_business_type, NULL, v.order_position, TRUE, FALSE
FROM (
    SELECT 'Agricultures' AS business_type, 'Aquaculture' AS sub_business_type, 1 AS order_position
    UNION ALL SELECT 'Agricultures', 'Other Aquaculture', 2
    UNION ALL SELECT 'Agricultures', 'Animal Raising', 3
    UNION ALL SELECT 'Agricultures', 'Other Animal Raising', 4
    UNION ALL SELECT 'Agricultures', 'Food & Beverage', 5
    UNION ALL SELECT 'Agricultures', 'Other Food & Beverage', 6
    UNION ALL SELECT 'Agricultures', 'Rice Production', 7
    UNION ALL SELECT 'Agricultures', 'Other Rice Production', 8
    UNION ALL SELECT 'Agricultures', 'Farming', 9
    UNION ALL SELECT 'Agricultures', 'Other Farming', 10

    UNION ALL SELECT 'Construction', 'Construction House', 1
    UNION ALL SELECT 'Construction', 'Construction Business', 2
    UNION ALL SELECT 'Construction', 'Other Construction', 3

    UNION ALL SELECT 'Household - Family', 'Family Consumptions', 1
    UNION ALL SELECT 'Household - Family', 'Other Family Consumptions', 2

    UNION ALL SELECT 'Service', 'Vehicle Repairing', 1
    UNION ALL SELECT 'Service', 'Salon', 2
    UNION ALL SELECT 'Service', 'Printing', 3
    UNION ALL SELECT 'Service', 'Other Service', 4
    UNION ALL SELECT 'Service', 'Other Event', 5
    UNION ALL SELECT 'Service', 'Machinery', 6
    UNION ALL SELECT 'Service', 'Food & Beverage', 7
    UNION ALL SELECT 'Service', 'Event', 8
    UNION ALL SELECT 'Service', 'Entertainment', 9
    UNION ALL SELECT 'Service', 'Energy', 10
    UNION ALL SELECT 'Service', 'Carpenter', 11
    UNION ALL SELECT 'Service', 'Accommodation', 12

    UNION ALL SELECT 'Trade and Commerce', 'Aquaculture', 1
    UNION ALL SELECT 'Trade and Commerce', 'Other Aquacultures', 2
    UNION ALL SELECT 'Trade and Commerce', 'Animal Raising', 3
    UNION ALL SELECT 'Trade and Commerce', 'Other Animal Raisings', 4
    UNION ALL SELECT 'Trade and Commerce', 'Agri-Product', 5
    UNION ALL SELECT 'Trade and Commerce', 'Other Agri-Products', 6
    UNION ALL SELECT 'Trade and Commerce', 'Handicraft', 7
    UNION ALL SELECT 'Trade and Commerce', 'Others Handicraft', 8

    UNION ALL SELECT 'Transportation', 'Transportation', 1
    UNION ALL SELECT 'Transportation', 'Other Transportations', 2

    UNION ALL SELECT 'Other Categories', 'Other Categories', 1
) v
JOIN m_code parent_code
  ON parent_code.code_name = 'Business Type'
JOIN m_code_value business_value
  ON business_value.code_id = parent_code.id
 AND business_value.code_value = v.business_type
JOIN m_code sub_code
  ON sub_code.code_name = CONCAT('Sub-Business Type - ', business_value.code_value)
WHERE NOT EXISTS (
    SELECT 1
    FROM m_code_value existing
    WHERE existing.code_id = sub_code.id
      AND existing.code_value = v.sub_business_type
);

COMMIT;
