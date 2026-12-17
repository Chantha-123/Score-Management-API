-- Collateral Type code and values from "06 GTU-ITD-01 Collateral Type.xlsx".
-- English labels are code_value; Khmer translations are code_description.
-- Safe to rerun: existing code names and code values are skipped.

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
