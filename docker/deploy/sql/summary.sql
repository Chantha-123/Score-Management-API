-- Read-only row counts, printed by update.ps1 before and after an update.
SELECT 'Clients' AS item, COUNT(*) AS total FROM m_client
UNION ALL SELECT 'Loans', COUNT(*) FROM m_loan
UNION ALL SELECT 'Loan transactions', COUNT(*) FROM m_loan_transaction
UNION ALL SELECT 'Users', COUNT(*) FROM m_appuser
UNION ALL SELECT 'Migrations applied', COUNT(*) FROM DATABASECHANGELOG;
