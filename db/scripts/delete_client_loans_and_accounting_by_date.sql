-- ============================================================
-- DELETE CLIENT + LOANS, AND ALL ACCOUNTING / CLOSURE DATA
-- FROM AN INPUT DATE ONWARD
-- Apache Fineract Database Cleanup Script
--
-- Part A (accounting, from @target_date onward):
--   acc_gl_closure                    closures with closing_date >= @target_date
--   acc_unrealized_gain_loss          revaluations of those closures, or dated >= @target_date
--   acc_unrealized_gain_loss_detail   their per-account lines
--   acc_gl_journal_entry              every entry with entry_date >= @target_date
--                                     (manual, system/loan, closure conversion,
--                                     unrealised gain/loss and their reversals)
--
-- Part B (client): same as delete_client_and_loans.sql, phases 1-31
--   (incl. co-borrowers, fee checkpoints, account transfers, etc.).
--
-- Usage:
--   Set @target_date, @office_id and @client_id below.
--   @office_id = NULL  -> every office
--   @client_id = NULL  -> skip the client part, only wipe accounting data
--   Run as is first: it ends in ROLLBACK. Check the counts, then switch
--   to COMMIT. Take a backup first (docker/deploy: db.ps1 -Action backup).
--
-- Notes:
--   * Loan / savings transactions dated >= @target_date that belong to
--     OTHER clients keep their rows but lose their journal entries.
--   * Daily spot rates (acc_daily_spot_rate) are NOT deleted.
--   * Entries before @target_date that were reversed by a deleted entry
--     are marked not-reversed again.
--   * Running balances from @target_date onward are flagged for
--     recalculation; run the "Update Accounting Running Balances" job
--     afterwards.
-- ============================================================

SET @target_date = '2026-12-18'; -- <-- CHANGE THIS: first date to wipe (yyyy-mm-dd)
SET @office_id   = NULL;         -- <-- NULL = all offices, or one office id
SET @client_id   = NULL;         -- <-- client id to delete, NULL = skip client part

-- ============================================================
-- Collect the ids to delete (temporary tables, because MySQL cannot
-- delete from a table it reads in the same statement's subquery)
-- ============================================================

DROP TEMPORARY TABLE IF EXISTS tmp_del_closures;
DROP TEMPORARY TABLE IF EXISTS tmp_del_ugl;
DROP TEMPORARY TABLE IF EXISTS tmp_del_journal_tx;
DROP TEMPORARY TABLE IF EXISTS tmp_del_journals;

-- Closures on or after the date
CREATE TEMPORARY TABLE tmp_del_closures AS
    SELECT id, khr_transaction_id, usd_transaction_id
    FROM   acc_gl_closure
    WHERE  closing_date >= @target_date
      AND  (@office_id IS NULL OR office_id = @office_id);

-- Unrealised gain/loss revaluations of those closures, or dated on/after the date
CREATE TEMPORARY TABLE tmp_del_ugl AS
    SELECT id, transaction_id
    FROM   acc_unrealized_gain_loss
    WHERE  (gl_closure_id IN (SELECT id FROM tmp_del_closures)
            OR revaluation_date >= @target_date)
      AND  (@office_id IS NULL OR office_id = @office_id);

-- Journal transaction ids posted by those closures
--   (conversion KHR + USD legs, gain/loss postings and their "R" reversals)
CREATE TEMPORARY TABLE tmp_del_journal_tx (transaction_id VARCHAR(50) PRIMARY KEY);
INSERT IGNORE INTO tmp_del_journal_tx
    SELECT khr_transaction_id FROM tmp_del_closures WHERE khr_transaction_id IS NOT NULL
    UNION SELECT usd_transaction_id FROM tmp_del_closures WHERE usd_transaction_id IS NOT NULL
    UNION SELECT transaction_id FROM tmp_del_ugl WHERE transaction_id IS NOT NULL
    UNION SELECT CONCAT(transaction_id, 'R') FROM tmp_del_ugl WHERE transaction_id IS NOT NULL;

-- Every journal entry to delete
CREATE TEMPORARY TABLE tmp_del_journals (id BIGINT PRIMARY KEY);
INSERT IGNORE INTO tmp_del_journals
    SELECT id FROM acc_gl_journal_entry
    WHERE  entry_date >= @target_date
      AND  (@office_id IS NULL OR office_id = @office_id)
    UNION
    SELECT je.id FROM acc_gl_journal_entry je
    INNER  JOIN tmp_del_journal_tx t ON t.transaction_id = je.transaction_id;

-- Preview of what Part A will delete
SELECT (SELECT COUNT(*) FROM tmp_del_closures) AS closures_to_delete,
       (SELECT COUNT(*) FROM tmp_del_ugl)      AS revaluations_to_delete,
       (SELECT COUNT(*) FROM tmp_del_journals) AS journal_entries_to_delete;

START TRANSACTION;

-- ============================================================
-- PART A - PHASE A1: Unrealised gain/loss details and revaluations
--   FK: detail -> revaluation -> acc_gl_closure
-- ============================================================

DELETE FROM acc_unrealized_gain_loss_detail
WHERE  unrealized_gain_loss_id IN (SELECT id FROM tmp_del_ugl);

DELETE FROM acc_unrealized_gain_loss
WHERE  id IN (SELECT id FROM tmp_del_ugl);

-- ============================================================
-- PART A - PHASE A2: Closures
--   (includes soft-deleted closures in the range)
-- ============================================================

DELETE FROM acc_gl_closure
WHERE  id IN (SELECT id FROM tmp_del_closures);

-- ============================================================
-- PART A - PHASE A3: Journal entries
--   Self-referencing FK reversal_id: break every link that touches a
--   deleted entry first. Older entries whose reversal is deleted are
--   no longer reversed.
-- ============================================================

UPDATE acc_gl_journal_entry
SET    reversal_id = NULL, reversed = 0
WHERE  reversal_id IN (SELECT id FROM tmp_del_journals)
  AND  id NOT IN (SELECT id FROM tmp_del_journals);

UPDATE acc_gl_journal_entry
SET    reversal_id = NULL
WHERE  id IN (SELECT id FROM tmp_del_journals)
  AND  reversal_id IS NOT NULL;

DELETE FROM acc_gl_journal_entry
WHERE  id IN (SELECT id FROM tmp_del_journals);

-- ============================================================
-- PART A - PHASE A4: Running balances
--   Organisation running balances span all offices, so every remaining
--   entry from the date onward is flagged for the recalculation job.
-- ============================================================

UPDATE acc_gl_journal_entry
SET    is_running_balance_calculated = 0
WHERE  entry_date >= @target_date;

-- ============================================================
-- PART B: CLIENT AND LOANS (same as delete_client_and_loans.sql)
--   Skipped automatically when @client_id is NULL.
-- ============================================================

-- ============================================================
-- PHASE 1: Notes for this client's loan transactions
--   Must precede loan-transaction deletion (FK: loan_transaction_id).
-- ============================================================

DELETE n
FROM   m_note n
INNER  JOIN m_loan_transaction lt ON lt.id = n.loan_transaction_id
WHERE  lt.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 2: Guarantor transaction records
--   FK chain: m_guarantor_transaction → m_guarantor_funding_details
--             → m_guarantor → m_loan
--   Also references m_loan_transaction (nullable FK) — cleared here
--   before loan transactions are deleted.
-- ============================================================

DELETE gt
FROM   m_guarantor_transaction gt
INNER  JOIN m_guarantor_funding_details gfd ON gfd.id = gt.guarantor_fund_detail_id
INNER  JOIN m_guarantor g                   ON g.id  = gfd.guarantor_id
WHERE  g.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 3: Accounting journal entries for loan transactions
--   FK: acc_gl_journal_entry.loan_transaction_id → m_loan_transaction
-- ============================================================

DELETE FROM acc_gl_journal_entry
WHERE  loan_transaction_id IN (
    SELECT id FROM m_loan_transaction
    WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
);

-- ============================================================
-- PHASE 4: Loan charge paid-by records
--   FK: m_loan_charge_paid_by.loan_transaction_id → m_loan_transaction
-- ============================================================

DELETE lcpb
FROM   m_loan_charge_paid_by lcpb
INNER  JOIN m_loan_transaction lt ON lt.id = lcpb.loan_transaction_id
WHERE  lt.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 5: Transaction-to-schedule mappings
--   FK: m_loan_transaction_repayment_schedule_mapping.loan_transaction_id
--       → m_loan_transaction
-- ============================================================

DELETE trsm
FROM   m_loan_transaction_repayment_schedule_mapping trsm
INNER  JOIN m_loan_transaction lt ON lt.id = trsm.loan_transaction_id
WHERE  lt.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 5b: Batch principal paydown + account transfers
--   m_loan_batch_principal_paydown -> m_loan_transaction + m_loan
--   m_account_transfer_transaction -> m_loan_transaction + transfer details
--   standing instruction history -> standing instructions -> transfer details
--   m_loan_topup -> transfer details (moved here from phase 22)
--   transfer details -> m_client (from/to) + m_loan (from/to)
-- ============================================================

DELETE FROM m_loan_batch_principal_paydown
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

DELETE att
FROM   m_account_transfer_transaction att
LEFT   JOIN m_account_transfer_details atd ON atd.id = att.account_transfer_details_id
WHERE  att.from_loan_transaction_id IN (SELECT lt.id FROM m_loan_transaction lt INNER JOIN m_loan l ON l.id = lt.loan_id WHERE l.client_id = @client_id)
   OR  att.to_loan_transaction_id   IN (SELECT lt.id FROM m_loan_transaction lt INNER JOIN m_loan l ON l.id = lt.loan_id WHERE l.client_id = @client_id)
   OR  atd.from_client_id = @client_id
   OR  atd.to_client_id   = @client_id
   OR  atd.from_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  atd.to_loan_account_id   IN (SELECT id FROM m_loan WHERE client_id = @client_id);

DELETE sih
FROM   m_account_transfer_standing_instructions_history sih
INNER  JOIN m_account_transfer_standing_instructions si ON si.id  = sih.standing_instruction_id
INNER  JOIN m_account_transfer_details atd               ON atd.id = si.account_transfer_details_id
WHERE  atd.from_client_id = @client_id
   OR  atd.to_client_id   = @client_id
   OR  atd.from_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  atd.to_loan_account_id   IN (SELECT id FROM m_loan WHERE client_id = @client_id);

DELETE si
FROM   m_account_transfer_standing_instructions si
INNER  JOIN m_account_transfer_details atd ON atd.id = si.account_transfer_details_id
WHERE  atd.from_client_id = @client_id
   OR  atd.to_client_id   = @client_id
   OR  atd.from_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  atd.to_loan_account_id   IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- Loan top-up linkage (references both m_loan and transfer details)
DELETE tu
FROM   m_loan_topup tu
LEFT   JOIN m_account_transfer_details atd ON atd.id = tu.account_transfer_details_id
WHERE  tu.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  atd.from_client_id = @client_id
   OR  atd.to_client_id   = @client_id
   OR  atd.from_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  atd.to_loan_account_id   IN (SELECT id FROM m_loan WHERE client_id = @client_id);

DELETE FROM m_account_transfer_details
WHERE  from_client_id = @client_id
   OR  to_client_id   = @client_id
   OR  from_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  to_loan_account_id   IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 6: Loan transactions
--   (all child FKs cleared in phases 1-5b)
-- ============================================================

DELETE FROM m_loan_transaction
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 7: Guarantor funding details & guarantors
--   (guarantor_transaction deleted in phase 2)
--   Note: m_guarantor_funding_details → m_portfolio_account_associations
--         (cleared here before portfolio associations are deleted)
-- ============================================================

DELETE FROM m_guarantor_funding_details
WHERE  guarantor_id IN (
    SELECT id FROM m_guarantor
    WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
);

DELETE FROM m_guarantor
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 8: Additional interest recalculation details
--   FK: → m_loan_repayment_schedule
-- ============================================================

DELETE lira
FROM   m_loan_interest_recalculation_additional_details lira
INNER  JOIN m_loan_repayment_schedule lrs ON lrs.id = lira.loan_repayment_schedule_id
WHERE  lrs.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 9: Overdue installment charges
--   FK: → m_loan_charge (→ m_loan) AND → m_loan_repayment_schedule
-- ============================================================

DELETE loic
FROM   m_loan_overdue_installment_charge loic
INNER  JOIN m_loan_charge lc ON lc.id = loic.loan_charge_id
WHERE  lc.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 10: Installment charges
--   FK: → m_loan_charge AND → m_loan_repayment_schedule
-- ============================================================

DELETE lic
FROM   m_loan_installment_charge lic
INNER  JOIN m_loan_charge lc ON lc.id = lic.loan_charge_id
WHERE  lc.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 11: Repayment schedule installments
-- ============================================================

DELETE FROM m_loan_repayment_schedule
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 12: Loan reschedule history
--   FK: → m_loan AND → m_loan_reschedule_request
--   Must be deleted before m_loan_reschedule_request.
-- ============================================================

DELETE FROM m_loan_repayment_schedule_history
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 13: Reschedule request → term variation mappings
--   FK: → m_loan_reschedule_request AND → m_loan_term_variations
--   Must be deleted before both referenced tables.
-- ============================================================

DELETE rrtvm
FROM   m_loan_reschedule_request_term_variations_mapping rrtvm
INNER  JOIN m_loan_reschedule_request lrr ON lrr.id = rrtvm.loan_reschedule_request_id
WHERE  lrr.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 14: Loan reschedule requests
-- ============================================================

DELETE FROM m_loan_reschedule_request
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 15: Loan tranche disbursement charges
--   FK: → m_loan_charge AND → m_loan_disbursement_detail
--   Must be deleted before both referenced tables.
-- ============================================================

DELETE ltdc
FROM   m_loan_tranche_disbursement_charge ltdc
INNER  JOIN m_loan_charge lc ON lc.id = ltdc.loan_charge_id
WHERE  lc.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 15b: Loan fee lock checkpoints
--   FK: → m_loan AND → m_loan_charge
-- ============================================================

DELETE FROM m_loan_fee_checkpoint
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 16: Loan charges
-- ============================================================

DELETE FROM m_loan_charge
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 17: Loan disbursement details
-- ============================================================

DELETE FROM m_loan_disbursement_detail
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 18: Loan collateral management
--   FK: → m_loan AND → m_client_collateral_management
--   Must be deleted before m_client_collateral_management.
-- ============================================================

DELETE FROM m_loan_collateral_management
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 19: Loan collateral (legacy)
-- ============================================================

DELETE FROM m_loan_collateral
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 20: Post-dated checks (repayment instruments)
-- ============================================================

DELETE FROM m_repayment_with_post_dated_checks
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 21: Loan term variations
--   Self-referential (parent_id FK within same table).
--   Delete children before parents using a JOIN instead of
--   a same-table subquery (MySQL restriction).
-- ============================================================

-- 21a. Children
DELETE child
FROM   m_loan_term_variations child
INNER  JOIN m_loan_term_variations parent ON parent.id = child.parent_id
WHERE  parent.loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- 21b. Root records
DELETE FROM m_loan_term_variations
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 22: Remaining loan-level satellite tables
-- ============================================================

-- Loan tranche charges
DELETE FROM m_loan_tranche_charges
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- Loan officer assignment history
DELETE FROM m_loan_officer_assignment_history
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- Loan interest recalculation configuration
DELETE FROM m_loan_recalculation_details
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 23: Portfolio account associations
--   FK: loan_account_id / linked_loan_account_id → m_loan
--   Also used by m_guarantor_funding_details (cleared in phase 7).
-- ============================================================

DELETE FROM m_portfolio_account_associations
WHERE  loan_account_id        IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  linked_loan_account_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 24: Notes for loans
--   (loan_transaction notes already cleared in phase 1)
-- ============================================================

DELETE FROM m_note
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 24b: Co-borrowers, arrears aging, loan rates
--   m_loan_co_borrower: rows on this client's loans AND rows where
--   this client is a co-borrower on another client's loan.
-- ============================================================

DELETE FROM m_loan_co_borrower
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id)
   OR  client_id = @client_id;

DELETE FROM m_loan_arrears_aging
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

DELETE FROM m_loan_rate
WHERE  loan_id IN (SELECT id FROM m_loan WHERE client_id = @client_id);

-- ============================================================
-- PHASE 25: Loan accounts
--   All child FKs have been cleared in phases 1-24b.
-- ============================================================

DELETE FROM m_loan
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 26: Client collateral management
--   m_loan_collateral_management (FK) cleared in phase 18.
-- ============================================================

DELETE FROM m_client_collateral_management
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 27: Client charge chain
--   m_client_charge_paid_by → m_client_transaction + m_client_charge
-- ============================================================

-- 27a. Charge paid-by pivot
DELETE ccpb
FROM   m_client_charge_paid_by ccpb
INNER  JOIN m_client_transaction ct ON ct.id = ccpb.client_transaction_id
WHERE  ct.client_id = @client_id;

-- 27b. Client charges
DELETE FROM m_client_charge
WHERE  client_id = @client_id;

-- 27c. Client transactions
DELETE FROM m_client_transaction
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 28: Remaining client satellite tables
-- ============================================================

DELETE FROM m_client_address
WHERE  client_id = @client_id;

DELETE FROM m_client_identifier
WHERE  client_id = @client_id;

DELETE FROM m_family_members
WHERE  client_id = @client_id;

DELETE FROM m_client_non_person
WHERE  client_id = @client_id;

DELETE FROM m_client_transfer_details
WHERE  client_id = @client_id;

DELETE FROM m_client_attendance
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 29: Client notes
-- ============================================================

DELETE FROM m_note
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 30: Group membership join table
-- ============================================================

DELETE FROM m_group_client
WHERE  client_id = @client_id;

-- ============================================================
-- PHASE 30b: Other client references
--   (savings / share accounts are NOT handled: if the client has any,
--    phase 31 stops with a foreign key error)
-- ============================================================

DELETE FROM m_group_roles                     WHERE client_id = @client_id;
DELETE FROM m_survey_scorecards               WHERE client_id = @client_id;
DELETE FROM m_selfservice_user_client_mapping WHERE client_id = @client_id;
DELETE FROM client_device_registration        WHERE client_id = @client_id;
DELETE FROM request_audit_table               WHERE client_id = @client_id;
DELETE FROM sms_messages_outbound             WHERE client_id = @client_id;
DELETE FROM scheduled_email_messages_outbound WHERE client_id = @client_id;

-- ============================================================
-- PHASE 31: Client record
--   All child FKs cleared in phases 26-30b.
-- ============================================================

DELETE FROM m_client
WHERE  id = @client_id;

-- ============================================================
-- Verify nothing was missed - expected: 0 rows
-- ============================================================
SELECT COUNT(*) AS remaining_closures
FROM   acc_gl_closure
WHERE  closing_date >= @target_date AND (@office_id IS NULL OR office_id = @office_id);

SELECT COUNT(*) AS remaining_revaluations
FROM   acc_unrealized_gain_loss
WHERE  revaluation_date >= @target_date AND (@office_id IS NULL OR office_id = @office_id);

SELECT COUNT(*) AS remaining_journal_entries
FROM   acc_gl_journal_entry
WHERE  entry_date >= @target_date AND (@office_id IS NULL OR office_id = @office_id);

SELECT COUNT(*) AS remaining_loans    FROM m_loan          WHERE client_id = @client_id;
SELECT COUNT(*) AS remaining_charges  FROM m_client_charge WHERE client_id = @client_id;
SELECT COUNT(*) AS remaining_client   FROM m_client        WHERE id = @client_id;

-- COMMIT;   -- Uncomment after reviewing the verification counts above
ROLLBACK;    -- Safety: remove this line (and uncomment COMMIT) once verified
