-- Reference data for release 1.0.16, run on fineract_default AFTER the 1.0.16 migration (update.ps1 does both).
-- Adds only what is missing: 18 collateral types, 7 business types, 38 sub-business types, the Admin role.
-- No users, clients or loans are added or changed. English is code_value, Khmer is code_description.
-- One transaction: any error undoes everything. Safe to rerun.
-- Built from db/scripts/insert_collateral_type_code_values.sql and insert_business_sub_business_code_values.sql.

START TRANSACTION;

-- 1. Collateral types --------------------------------------------------------
INSERT INTO m_code (code_name, is_system_defined)
SELECT 'Collateral Type', TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM m_code WHERE code_name = 'Collateral Type'
);

INSERT INTO m_code_value
    (code_id, code_value, code_description, order_position, is_active, is_mandatory)
SELECT c.id, v.code_value, v.code_description, v.order_position, TRUE, FALSE
FROM m_code c
JOIN (
    SELECT 'Motor Pawn' AS code_value, 'បញ្ចាំម៉ូតូ' AS code_description, 1 AS order_position
    UNION ALL SELECT 'ID Motor Pawn', 'បញ្ចាំកាតគ្រីម៉ូតូ', 2
    UNION ALL SELECT 'ID Motor Install Pawn', 'បញ្ចាំម៉ូតូរំលស់', 3
    UNION ALL SELECT 'Car Pawn', 'បញ្ចាំរថយន្ត', 4
    UNION ALL SELECT 'ID Car Pawn', 'បញ្ចាំកាតគ្រីរថយន្ត', 5
    UNION ALL SELECT 'Hard Title Mortgage Pawn', 'បញ្ចាំប្លង់រឹង', 6
    UNION ALL SELECT 'Hard Title House Mortgage Pawn', 'បញ្ចាំប្លង់រឹងដី - ផ្ទះ', 7
    UNION ALL SELECT 'Soft Title Mortgage Pawn', 'បញ្ចាំប្លង់ទន់ដី', 8
    UNION ALL SELECT 'Soft Title House Mortgage Pawn', 'បញ្ចាំប្លង់ទន់ដី - ផ្ទះ', 9
    UNION ALL SELECT 'Phone Pawn', 'បញ្ចាំទូរស័ព្ទ', 10
    UNION ALL SELECT 'Phone Install Pawn', 'បញ្ចាំទូរស័ព្ទរំលស់', 11
    UNION ALL SELECT 'Electronic Pawn', 'បញ្ចាំអេឡិចត្រូនិក', 12
    UNION ALL SELECT 'Electronic Install Pawn', 'បញ្ចាំអេឡិចត្រូនិករំលស់', 13
    UNION ALL SELECT 'Jewelry Pawn', 'បញ្ចាំគ្រឿងអលង្ការ', 14
    UNION ALL SELECT 'Small Re-finance Pawn', 'បញ្ចាំបង្វិលតូច', 15
    UNION ALL SELECT 'Big Re-finance Pawn', 'បញ្ចាំបង្វិលធំ', 16
    UNION ALL SELECT 'Other Collateral Pawn', 'បញ្ចាំទ្រព្យផ្សេង', 17
    UNION ALL SELECT 'Other Pawn', 'បញ្ចាំផ្សេង', 18
) v ON 1 = 1
WHERE c.code_name = 'Collateral Type'
  AND NOT EXISTS (
      SELECT 1
      FROM m_code_value existing
      WHERE existing.code_id = c.id
        AND existing.code_value = v.code_value
  );

-- 2. Business and sub-business types ------------------------------------------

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

-- 3. Admin role ----------------------------------------------------------------
-- Permissions are granted only when this script creates the role; an existing Admin role is left as it is.
SET @admin_role_missing = (SELECT COUNT(*) = 0 FROM m_role WHERE name = 'Admin');

INSERT INTO m_role (name, description, is_disabled)
SELECT 'Admin', 'Admin', FALSE FROM DUAL WHERE @admin_role_missing = 1;

INSERT INTO m_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM m_role r
JOIN m_permission p ON p.code IN ('ALL_FUNCTIONS', 'ALL_FUNCTIONS_READ', 'CHECKER_SUPER_USER', 'REPORTING_SUPER_USER')
WHERE r.name = 'Admin' AND @admin_role_missing = 1;

COMMIT;

-- Result: expect at least 18, 7 and 38; 4 for an Admin role created by this script
SELECT 'Collateral types' AS item, COUNT(*) AS total FROM m_code_value v JOIN m_code c ON c.id = v.code_id WHERE c.code_name = 'Collateral Type'
UNION ALL SELECT 'Business types', COUNT(*) FROM m_code_value v JOIN m_code c ON c.id = v.code_id WHERE c.code_name = 'Business Type'
UNION ALL SELECT 'Sub-business types', COUNT(*) FROM m_code_value v JOIN m_code c ON c.id = v.code_id WHERE c.code_name LIKE 'Sub-Business Type - %'
UNION ALL SELECT 'Admin role permissions', COUNT(*) FROM m_role_permission rp JOIN m_role r ON r.id = rp.role_id WHERE r.name = 'Admin';
