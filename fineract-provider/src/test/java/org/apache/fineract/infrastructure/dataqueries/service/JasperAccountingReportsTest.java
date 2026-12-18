/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.dataqueries.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JasperAccountingReportsTest {

    private static final String TRIAL_BALANCE = "reports/trial-balance.jrxml";
    private static final String TRIAL_BALANCE_KHR_USD = "reports/trial-balance-khr-usd.jrxml";
    private static final String BALANCE_SHEET_KHR_USD = "reports/balance-sheet-khr-usd.jrxml";
    private static final String INCOME_STATEMENT_KHR_USD = "reports/income-statement-khr-usd.jrxml";
    private static final String INCOME_STATEMENT = "reports/income-statement.jrxml";
    private static final String BALANCE_SHEET = "reports/balance-sheet.jrxml";
    private static final String GENERAL_LEDGER = "reports/generalledgerreport.jrxml";

    @ParameterizedTest
    @ValueSource(strings = { TRIAL_BALANCE, TRIAL_BALANCE_KHR_USD, BALANCE_SHEET_KHR_USD, INCOME_STATEMENT_KHR_USD, INCOME_STATEMENT,
            BALANCE_SHEET, GENERAL_LEDGER })
    void sqlIsPortableAndBound(final String location) throws Exception {
        final String sql = compile(location).getQuery().getText();

        assertFalse(sql.contains("${"), location + " still has stretchy ${...} placeholders");
        assertFalse(sql.contains("$P!{"), location + " uses raw $P!{...} substitution");
        final String upper = sql.toUpperCase(Locale.ROOT);
        for (final String function : List.of("NOW()", "CURDATE()", "CURRENT_DATE", "SYSDATE", "IFNULL", "DATE_SUB", "INTERVAL")) {
            assertFalse(upper.contains(function), location + " uses " + function);
        }
        assertFalse(sql.contains("\""), location + " has a double-quoted string literal or identifier");
        assertFalse(sql.contains("`"), location + " has backticks");
        assertTrue(sql.contains("LIKE CONCAT($P{currentUserHierarchy}, '%')"), location + " must restrict to the user's office hierarchy");
    }

    @Test
    void trialBalanceGroupsByCurrencyAndAccountTypeWithTotals() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(trialBalanceRow("USD", 1, "Assets", "10100", "សាច់ប្រាក់ (Cash)", "1000.50", null));
        rows.add(trialBalanceRow("USD", 2, "Liabilities", "20100", "Savings deposits", null, "400.25"));
        rows.add(trialBalanceRow("USD", 3, "Equity", "30100", "Share capital", null, "200.00"));
        rows.add(trialBalanceRow("USD", 4, "Income", "40100", "Interest income", null, "600.25"));
        rows.add(trialBalanceRow("USD", 5, "Expenses", "50100", "Salaries", "200.00", null));
        rows.add(trialBalanceRow("KHR", 1, "Assets", "10100", "Cash", "4000000", null));
        rows.add(trialBalanceRow("KHR", 3, "Equity", "30100", "Share capital", null, "4000000"));

        final JasperPrint print = fill(TRIAL_BALANCE, rows, Map.of("officeId", 1L));

        final String csv = exportPdfAndCsv(print);
        assertTrue(csv.contains("Total Assets"), csv);
        assertTrue(csv.contains("1,200.50"), "USD debit and credit totals: " + csv);
        assertTrue(csv.contains("4,000,000.00"), "KHR is totalled separately: " + csv);
        assertTrue(csv.contains("សាច់ប្រាក់"), "Khmer account names survive: " + csv);
    }

    @Test
    void trialBalanceKhrUsdShowsHeaderSubtotalsCurrencyColumnsAndBaseUsdTotals() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        // header rows carry the subtotals of their sub-accounts; grand totals add detail rows only
        rows.add(khrUsdRow("111101", "Cash on Hand and in Vault – KHR", 2, "8000000", "0", "0", "0", "2000", "0", 0));
        rows.add(khrUsdRow("11110101", "Cash on Hand and in Vault – KHR", 1, "8000000", "0", "0", "0", "2000", "0", 0));
        rows.add(khrUsdRow("111102", "Cash on Hand and in Vault – USD", 2, "0", "0", "1500.25", "0", "1500.25", "0", 0));
        rows.add(khrUsdRow("11110201", "Cash on Hand and in Vault – USD", 1, "0", "0", "1500.25", "0", "1500.25", "0", 0));
        rows.add(khrUsdRow("40020101", "Paid up Capital – KHR", 1, "0", "8000000", "0", "0", "0", "2000", 0));
        rows.add(khrUsdRow("40020201", "Paid up Capital – USD", 1, "0", "0", "0", "1500.25", "0", "1500.25", 0));

        final String csv = exportPdfAndCsv(
                fill(TRIAL_BALANCE_KHR_USD, rows, Map.of("officeId", 1L, "endDate", java.sql.Date.valueOf("2026-10-31"))));

        assertTrue(csv.contains("TOTAL"), csv);
        assertTrue(csv.contains("8,000,000.00"), "KHR debit and credit totals: " + csv);
        assertTrue(csv.contains("3,500.25"), "BASE - USD totals add converted KHR and USD: " + csv);
        assertFalse(csv.contains("16,000,000.00"), "header subtotals are not added into the grand total: " + csv);
        assertTrue(csv.contains("Balanced"), csv);
    }

    @ParameterizedTest
    @ValueSource(strings = { TRIAL_BALANCE_KHR_USD, BALANCE_SHEET_KHR_USD, INCOME_STATEMENT_KHR_USD })
    void khrUsdStatementsListOnlyAccountsWithABalance(final String location) throws Exception {
        final String sql = compile(location).getQuery().getText();

        assertTrue(sql.contains("THEN 1 ELSE 0 END) > 0"),
                location + " must leave out zero-balance detail accounts and headers with nothing under them");
    }

    @Test
    void trialBalanceKhrUsdReportsKhrBalancesWithoutRate() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        final Map<String, Object> row = khrUsdRow("11110101", "Cash on Hand and in Vault – KHR", 1, "4000", "0", "0", "0", "0", "0", 1);
        row.put("khr_rate", null);
        row.put("khr_rate_date", null);
        rows.add(row);

        final String csv = exportPdfAndCsv(fill(TRIAL_BALANCE_KHR_USD, rows, Map.of("officeId", 2L)));

        assertTrue(csv.contains("1 account(s) with a KHR balance are left out of BASE - USD"), csv);
    }

    @Test
    void balanceSheetKhrUsdTotalsSectionsAndChecksBalance() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(bsRow(1, "111102", "Cash on Hand and in Vault – USD", 2, "1500.00", "0"));
        rows.add(bsRow(1, "11110201", "Cash on Hand and in Vault – USD", 1, "1500.00", "0"));
        rows.add(bsRow(1, "11110101", "Cash on Hand and in Vault – KHR", 1, "0", "4000000"));
        rows.add(bsRow(2, "15110201", "Standard Pawn – Motor Pawn – USD", 1, "500.00", "0"));
        rows.add(bsRow(5, "32110201", "Accounts Payables to Suppliers – USD", 1, "250.00", "0"));
        rows.add(bsRow(7, "40020201", "Paid up Capital – USD", 1, "1700.00", "0"));
        rows.add(bsRow(7, "40020101", "Paid up Capital – KHR", 1, "0", "4000000"));
        rows.add(bsRow(7, null, "Net income not yet closed to equity", 1, "50.00", "0"));

        final String csv = exportPdfAndCsv(fill(BALANCE_SHEET_KHR_USD, rows, Map.of("endDate", java.sql.Date.valueOf("2026-10-31"))));

        assertTrue(csv.contains("Total Current Assets"), csv);
        assertTrue(csv.contains("Total Assets"), csv);
        assertTrue(csv.contains("2,000.00"), "total assets in USD, header row not counted twice: " + csv);
        assertTrue(csv.contains("Total Liabilities and Owner's Equity"), csv);
        assertTrue(csv.contains("USD balanced"), csv);
        assertTrue(csv.contains("KHR balanced"), csv);
    }

    @Test
    void incomeStatementKhrUsdShowsMonthAndYearToDateNetIncome() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(isRow(2, "51110201", "Interest Income - Standard Pawn – Motor Pawn – USD", 1, "300.00", "0", "900.00", "0"));
        rows.add(isRow(3, "52110101", "Fee from – Motor Pawn – KHR", 1, "0", "40000", "0", "120000"));
        rows.add(isRow(7, "63150201", "Office Rental Expense – USD", 1, "100.00", "0", "400.00", "0"));
        rows.add(isRow(9, "64110201", "Income Tax Expense-Profit 20% – USD", 1, "40.00", "0", "100.00", "0"));

        final String csv = exportPdfAndCsv(
                fill(INCOME_STATEMENT_KHR_USD, rows, Map.of("officeId", 1L, "endDate", java.sql.Date.valueOf("2026-10-31"))));

        assertTrue(csv.contains("Total Revenues"), csv);
        assertTrue(csv.contains("Net Income Before Taxes"), csv);
        assertTrue(csv.contains("200.00"), "month net income before taxes: " + csv);
        assertTrue(csv.contains("160.00"), "month net income after tax: " + csv);
        assertTrue(csv.contains("400.00"), "year to date net income after tax: " + csv);
        assertTrue(csv.contains("120,000.00"), "KHR stays in its own column: " + csv);
    }

    @Test
    void incomeStatementShowsNetIncomePerCurrency() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(statementRow("USD", 4, "Income", "40100", "Interest income", "1500.00"));
        rows.add(statementRow("USD", 4, "Income", "40200", "Fee income", "250.00"));
        rows.add(statementRow("USD", 5, "Expenses", "50100", "Salaries", "1000.00"));

        final String csv = exportPdfAndCsv(fill(INCOME_STATEMENT, rows, Map.of("officeId", 2L)));

        assertTrue(csv.contains("1,750.00"), "total income: " + csv);
        assertTrue(csv.contains("Net income (USD)"), csv);
        assertTrue(csv.contains("750.00"), "net income: " + csv);
    }

    @Test
    void balanceSheetComparesAssetsWithLiabilitiesAndEquity() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(statementRow("USD", 1, "Assets", "10100", "Cash", "5000.00"));
        rows.add(statementRow("USD", 2, "Liabilities", "20100", "Savings deposits", "3000.00"));
        rows.add(statementRow("USD", 3, "Equity", "30100", "Share capital", "1500.00"));

        final String csv = exportPdfAndCsv(fill(BALANCE_SHEET, rows, Map.of("endDate", java.sql.Date.valueOf("2026-10-31"))));

        assertTrue(csv.contains("5,000.00"), "total assets: " + csv);
        assertTrue(csv.contains("4,500.00"), "liabilities + equity: " + csv);
        assertTrue(csv.contains("500.00"), "difference: " + csv);
    }

    @Test
    void generalLedgerShowsOpeningRunningAndClosingBalance() throws Exception {
        final List<Map<String, ?>> rows = new ArrayList<>();
        rows.add(ledgerRow("2026-10-02", 101L, null, "Loan disbursement", "40100-Loan portfolio", "200.00", "0", "200.00"));
        rows.add(ledgerRow("2026-10-05", 105L, 105L, "Manual adjustment", "50100-Salaries", "0", "50.00", "-50.00"));

        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("GLAccountNO", 7L);
        parameters.put("startDate", java.sql.Date.valueOf("2026-10-01"));
        final String csv = exportPdfAndCsv(fill(GENERAL_LEDGER, rows, parameters));

        assertTrue(csv.contains("Opening balance"), csv);
        assertTrue(csv.contains("1,200.00"), "running balance after the first row: " + csv);
        assertTrue(csv.contains("1,150.00"), "running / closing balance: " + csv);
        assertTrue(csv.contains("System"), "system entries are labelled: " + csv);
    }

    @Test
    void generalLedgerOpeningBalanceCutOffMatchesStretchySql() throws Exception {
        final JasperReport template = compile(GENERAL_LEDGER);
        final Map<String, Object> parameters = baseParameters();
        parameters.put("startDate", java.sql.Date.valueOf("2026-10-01"));
        final JasperPrint print = JasperFillManager.fillReport(template, parameters,
                new JRMapCollectionDataSource(List.of(ledgerRow("2026-10-02", 1L, null, "x", "y", "1", "0", "1"))));
        assertEquals(1, print.getPages().size());
        // DATE_SUB(startDate, INTERVAL 2 DAY) in the stretchy SQL
        assertEquals(java.sql.Date.valueOf("2026-09-29"), parameters.get("openingBalanceDate"));
    }

    private static Map<String, Object> trialBalanceRow(final String currency, final int classification, final String type,
            final String glCode, final String name, final String debit, final String credit) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "Head Office");
        row.put("currency_code", currency);
        row.put("classification_enum", classification);
        row.put("account_type", type);
        row.put("gl_code", glCode);
        row.put("account_name", name);
        row.put("debit_balance", debit == null ? null : new BigDecimal(debit));
        row.put("credit_balance", credit == null ? null : new BigDecimal(credit));
        return row;
    }

    private static Map<String, Object> khrUsdRow(final String glCode, final String name, final int usage, final String khrDr,
            final String khrCr, final String usdDr, final String usdCr, final String baseDr, final String baseCr, final int missingRate) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "Srei Santhor - Preaek Rumdeng");
        row.put("khr_rate", new BigDecimal("4000"));
        row.put("khr_rate_date", java.sql.Date.valueOf("2026-10-31"));
        row.put("gl_code", glCode);
        row.put("account_name", name);
        row.put("account_usage", usage);
        row.put("khr_dr", new BigDecimal(khrDr));
        row.put("khr_cr", new BigDecimal(khrCr));
        row.put("usd_dr", new BigDecimal(usdDr));
        row.put("usd_cr", new BigDecimal(usdCr));
        row.put("base_dr", new BigDecimal(baseDr));
        row.put("base_cr", new BigDecimal(baseCr));
        row.put("missing_rate_count", new BigDecimal(missingRate));
        return row;
    }

    private static Map<String, Object> bsRow(final int section, final String glCode, final String name, final int usage, final String usd,
            final String khr) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "Srei Santhor - Preaek Rumdeng");
        row.put("section_order", section);
        row.put("gl_code", glCode);
        row.put("account_name", name);
        row.put("account_usage", usage);
        row.put("usd_balance", new BigDecimal(usd));
        row.put("khr_balance", new BigDecimal(khr));
        return row;
    }

    private static Map<String, Object> isRow(final int section, final String glCode, final String name, final int usage,
            final String monthUsd, final String monthKhr, final String ytdUsd, final String ytdKhr) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "Srei Santhor - Preaek Rumdeng");
        row.put("section_order", section);
        row.put("gl_code", glCode);
        row.put("account_name", name);
        row.put("account_usage", usage);
        row.put("month_usd", new BigDecimal(monthUsd));
        row.put("month_khr", new BigDecimal(monthKhr));
        row.put("ytd_usd", new BigDecimal(ytdUsd));
        row.put("ytd_khr", new BigDecimal(ytdKhr));
        return row;
    }

    private static Map<String, Object> statementRow(final String currency, final int classification, final String type, final String glCode,
            final String name, final String balance) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "សាខា ភ្នំពេញ");
        row.put("currency_code", currency);
        row.put("classification_enum", classification);
        row.put("account_type", type);
        row.put("gl_code", glCode);
        row.put("account_name", name);
        row.put("balance", new BigDecimal(balance));
        return row;
    }

    private static Map<String, Object> ledgerRow(final String date, final Long firstEntryId, final Long manualEntryId,
            final String description, final String contraAccount, final String debit, final String credit, final String movement) {
        final Map<String, Object> row = new HashMap<>();
        row.put("selected_office_name", "Head Office");
        row.put("report_header", "10100-Cash");
        row.put("entry_date", java.sql.Date.valueOf(date));
        row.put("description", description);
        row.put("account_name", contraAccount);
        row.put("manual_entry_id", manualEntryId);
        row.put("first_entry_id", firstEntryId);
        row.put("debit_amount", new BigDecimal(debit));
        row.put("credit_amount", new BigDecimal(credit));
        row.put("opening_balance", new BigDecimal("1000.00"));
        row.put("movement", new BigDecimal(movement));
        return row;
    }

    private JasperReport compile(final String location) throws Exception {
        try (InputStream jrxml = getClass().getClassLoader().getResourceAsStream(location)) {
            return JasperCompileManager.compileReport(jrxml);
        }
    }

    private JasperPrint fill(final String location, final List<Map<String, ?>> rows, final Map<String, Object> reportParameters)
            throws Exception {
        final Map<String, Object> parameters = baseParameters();
        parameters.putAll(reportParameters);
        final JasperPrint print = JasperFillManager.fillReport(compile(location), parameters, new JRMapCollectionDataSource(rows));
        assertFalse(print.getPages().isEmpty(), location + " produced no pages");
        return print;
    }

    private static Map<String, Object> baseParameters() {
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put(JasperReportingProcessService.CURRENT_DATE, java.sql.Date.valueOf("2026-10-20"));
        parameters.put(JasperReportingProcessService.CURRENT_DATE_TIME, java.sql.Timestamp.valueOf("2026-10-20 10:00:00"));
        parameters.put(JasperReportingProcessService.CURRENT_USER_NAME, "mifos");
        parameters.put(JasperReportingProcessService.CURRENT_USER_HIERARCHY, ".");
        parameters.put(JRParameter.REPORT_LOCALE, Locale.ENGLISH);
        parameters.put(JRParameter.REPORT_TIME_ZONE, TimeZone.getTimeZone("Asia/Bangkok"));
        return parameters;
    }

    private static String exportPdfAndCsv(final JasperPrint print) throws Exception {
        final byte[] pdf = JasperExportManager.exportReportToPdf(print);
        assertTrue(new String(pdf, 0, 4, StandardCharsets.US_ASCII).startsWith("%PDF"));
        return new String(JasperReportingProcessService.exportCsv(print), StandardCharsets.UTF_8);
    }
}
