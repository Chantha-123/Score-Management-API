-- ============================================================================
-- DELETE ALL CLIENTS AND ALL LOANS (TEST DATABASES ONLY)  -  MariaDB / fineract_default
--
-- Deletes : every client, loan (incl. group loans), savings/share account, and
--           their transactions, system-posted journal entries, charges,
--           schedules, guarantors, collateral, co-borrowers, documents, notes,
--           notifications and client/loan audit rows.
-- Keeps   : users, roles, offices, staff, groups, products, charge definitions,
--           codes, GL accounts, manual journal entries, reports, settings.
--
-- One transaction with foreign key checks ON: any error undoes everything.
-- Stop the API first and take a backup (db.ps1 -Action sql does the backup).
-- Uploaded files on disk are not removed, only their database rows.
-- ============================================================================

CREATE TEMPORARY TABLE tmp_images    AS SELECT image_id AS id FROM m_client WHERE image_id IS NOT NULL;
CREATE TEMPORARY TABLE tmp_addresses AS SELECT DISTINCT address_id AS id FROM m_client_address WHERE address_id IS NOT NULL;
-- calendar entity types: 1 client, 3 loan, 5 savings, 6/7 loan interest recalculation
CREATE TEMPORARY TABLE tmp_calendars AS SELECT DISTINCT calendar_id AS id FROM m_calendar_instance WHERE entity_type_enum IN (1,3,5,6,7);
CREATE TEMPORARY TABLE tmp_payments  AS
    SELECT payment_detail_id AS id FROM m_loan_transaction WHERE payment_detail_id IS NOT NULL
    UNION SELECT payment_detail_id FROM m_savings_account_transaction WHERE payment_detail_id IS NOT NULL;
-- entries posted by the system for loans, savings, clients and shares; manual entries are not matched
CREATE TEMPORARY TABLE tmp_journals  AS
    SELECT id FROM acc_gl_journal_entry
    WHERE loan_transaction_id IS NOT NULL OR savings_transaction_id IS NOT NULL
       OR client_transaction_id IS NOT NULL OR share_transaction_id IS NOT NULL;

START TRANSACTION;

-- 1. Accounting -------------------------------------------------------------
UPDATE acc_gl_journal_entry SET reversal_id = NULL
WHERE  id IN (SELECT id FROM tmp_journals) OR reversal_id IN (SELECT id FROM tmp_journals);
DELETE FROM acc_gl_journal_entry WHERE id IN (SELECT id FROM tmp_journals);
-- the "Update Accounting Running Balances" job then recalculates what is left
UPDATE acc_gl_journal_entry SET is_running_balance_calculated = 0;

-- 2. Notes, messages, transfers, guarantors ----------------------------------
DELETE FROM m_note WHERE client_id IS NOT NULL OR loan_id IS NOT NULL OR loan_transaction_id IS NOT NULL
                      OR savings_account_id IS NOT NULL OR savings_account_transaction_id IS NOT NULL OR share_account_id IS NOT NULL;
DELETE FROM scheduled_email_messages_outbound WHERE client_id IS NOT NULL;
DELETE FROM sms_messages_outbound             WHERE client_id IS NOT NULL;
DELETE FROM m_loan_topup;
DELETE FROM m_account_transfer_transaction;
DELETE FROM m_account_transfer_standing_instructions_history;
DELETE FROM m_account_transfer_standing_instructions;
DELETE FROM m_account_transfer_details;
DELETE FROM m_guarantor_transaction;
DELETE FROM m_guarantor_funding_details;
DELETE FROM m_guarantor;
DELETE FROM m_deposit_account_on_hold_transaction;
DELETE FROM m_portfolio_account_associations;

-- 3. Loans --------------------------------------------------------------------
DELETE FROM m_loan_batch_principal_paydown;
DELETE FROM m_loan_collateral_management;
DELETE FROM m_loan_charge_paid_by;
DELETE FROM m_loan_transaction_repayment_schedule_mapping;
DELETE FROM m_loan_installment_charge;
DELETE FROM m_loan_overdue_installment_charge;
DELETE FROM m_loan_tranche_disbursement_charge;
DELETE FROM m_loan_interest_recalculation_additional_details;
DELETE FROM m_repayment_with_post_dated_checks;
DELETE FROM m_loan_reschedule_request_term_variations_mapping;
DELETE FROM m_loan_repayment_schedule_history;
DELETE FROM m_loan_reschedule_request;
DELETE FROM m_loan_term_variations;
DELETE FROM m_loan_transaction;
DELETE FROM m_loan_fee_checkpoint;
DELETE FROM m_loan_charge;
DELETE FROM m_loan_disbursement_detail;
DELETE FROM m_loan_repayment_schedule;
DELETE FROM m_loan_arrears_aging;
DELETE FROM m_loan_collateral;
DELETE FROM m_loan_co_borrower;
DELETE FROM m_loan_officer_assignment_history;
DELETE FROM m_loan_rate;
DELETE FROM m_loan_recalculation_details;
DELETE FROM m_loan_tranche_charges;
DELETE FROM m_loan;
DELETE FROM glim_accounts;

-- 4. Share and savings accounts ----------------------------------------------
DELETE FROM m_share_account_charge_paid_by;
DELETE FROM m_share_account_charge;
DELETE FROM m_share_account_dividend_details;
DELETE FROM m_share_account_transactions;
DELETE FROM m_share_account;
UPDATE m_client SET default_savings_account = NULL;
DELETE FROM interop_identifier;
DELETE FROM m_savings_account_charge_paid_by;
DELETE FROM m_savings_account_transaction_tax_details;
DELETE FROM m_savings_account_transaction;
DELETE FROM m_savings_account_charge;
DELETE FROM m_savings_interest_incentives;
DELETE FROM m_savings_account_interest_rate_slab;
DELETE FROM m_savings_account_interest_rate_chart;
DELETE FROM m_deposit_account_recurring_detail;
DELETE FROM m_deposit_account_term_and_preclosure;
DELETE FROM m_mandatory_savings_schedule;
DELETE FROM m_savings_officer_assignment_history;
DELETE FROM m_savings_account;
DELETE FROM gsim_accounts;

-- 5. Clients ------------------------------------------------------------------
DELETE FROM m_client_charge_paid_by;
DELETE FROM m_client_transaction;
DELETE FROM m_client_charge;
DELETE FROM m_client_collateral_management;
DELETE FROM m_client_address;
DELETE FROM m_client_attendance;
DELETE FROM m_client_identifier;
DELETE FROM m_client_non_person;
DELETE FROM m_client_transfer_details;
DELETE FROM m_family_members;
DELETE FROM m_group_client;
DELETE FROM m_group_roles WHERE client_id IS NOT NULL;
DELETE FROM m_survey_scorecards;
DELETE FROM m_selfservice_user_client_mapping;
DELETE FROM m_selfservice_beneficiaries_tpt;
DELETE FROM m_pocket_accounts_mapping;
DELETE FROM client_device_registration;
DELETE FROM request_audit_table;
DELETE FROM m_client;

-- 6. Rows linked by id only (no foreign key) ---------------------------------
DELETE FROM m_payment_detail
WHERE  id IN (SELECT id FROM tmp_payments)
  AND  id NOT IN (SELECT payment_details_id FROM acc_gl_journal_entry WHERE payment_details_id IS NOT NULL);
DELETE FROM m_image   WHERE id IN (SELECT id FROM tmp_images)
                        AND id NOT IN (SELECT image_id FROM m_staff WHERE image_id IS NOT NULL);
DELETE FROM m_address WHERE id IN (SELECT id FROM tmp_addresses);
DELETE FROM m_document WHERE parent_entity_type IN ('clients','client_identifiers','loans','savings');
DELETE FROM m_meeting WHERE calendar_instance_id IN (SELECT id FROM m_calendar_instance WHERE entity_type_enum IN (1,3,5,6,7));
DELETE FROM m_calendar_instance WHERE entity_type_enum IN (1,3,5,6,7);
DELETE FROM m_calendar_history WHERE calendar_id IN (SELECT id FROM tmp_calendars)
                                 AND calendar_id NOT IN (SELECT calendar_id FROM m_calendar_instance);
DELETE FROM m_calendar WHERE id IN (SELECT id FROM tmp_calendars)
                         AND id NOT IN (SELECT calendar_id FROM m_calendar_instance);
DELETE FROM notification_mapper WHERE notification_id IN
       (SELECT id FROM notification_generator WHERE object_type IN ('client','loan','savingsAccount','shareAccount'));
DELETE FROM notification_generator WHERE object_type IN ('client','loan','savingsAccount','shareAccount');
DELETE FROM m_portfolio_command_source WHERE client_id IS NOT NULL OR loan_id IS NOT NULL OR savings_account_id IS NOT NULL;

COMMIT;

-- 7. Restart numbering so the next client and loan are 000000001 --------------
ALTER TABLE m_client           AUTO_INCREMENT = 1;
ALTER TABLE m_loan             AUTO_INCREMENT = 1;
ALTER TABLE m_loan_transaction AUTO_INCREMENT = 1;

-- 8. Check: the first four must be 0 -----------------------------------------
SELECT (SELECT COUNT(*) FROM m_client)           AS clients,
       (SELECT COUNT(*) FROM m_loan)             AS loans,
       (SELECT COUNT(*) FROM m_loan_transaction) AS loan_transactions,
       (SELECT COUNT(*) FROM acc_gl_journal_entry WHERE loan_transaction_id IS NOT NULL) AS loan_journals,
       (SELECT COUNT(*) FROM acc_gl_journal_entry) AS manual_journals_kept,
       (SELECT COUNT(*) FROM m_product_loan)     AS loan_products_kept;
