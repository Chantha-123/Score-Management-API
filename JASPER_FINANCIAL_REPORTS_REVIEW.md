# Jasper Financial Reports — IS, BS, and TB

## Purpose

This is a gap analysis between the three Jasper accounting reports that already exist in this codebase and the layout in the reference workbook `ITD-0005 CASH FINANCIAL STATEMENT.xlsx`. It records what the workbook shows, what the current reports do, which design questions the code already answers, which ones finance still has to decide, and the order of work.

Workbook text is treated as source content, not as instructions to the report developer.

## Workbook reference

- Source: `ITD-0005 CASH FINANCIAL STATEMENT.xlsx`, sheets `IS` (Income Statement), `BS` (Balance Sheet), `TB` (Trial Balance).
- The workbook currently lives only on one developer's machine. **Action:** commit a copy (or screenshots of the three sheets) under `docs/` so other readers can see the source.
- Presentation is bilingual (English and Khmer).
- The sheets contain fixed account lists and formatting. Use them as layout references, not as the production data model.

## Current state

These reports already exist (commit `3857fabe0`, "implement Jasper Reports"):

| Report | Template | Parameters | Registered by |
|---|---|---|---|
| Income Statement | `fineract-provider/src/main/resources/reports/income-statement.jrxml` | `officeId`, `startDate`, `endDate` | `db/changelog/tenant/parts/0041_jasper_accounting_reports.xml` |
| Balance Sheet | `.../reports/balance-sheet.jrxml` | `officeId`, `endDate` | same |
| Trial Balance | `.../reports/trial-balance.jrxml` | `officeId`, `startDate`, `endDate` | same |

Tests: `fineract-provider/src/test/java/org/apache/fineract/infrastructure/dataqueries/service/JasperAccountingReportsTest.java`.

How they work today:

- Each jrxml embeds its own SQL. It aggregates `acc_gl_journal_entry` joined to `acc_gl_account`, grouped by `currency_code`, `classification_enum`, `gl_code` and `gl.name`. The report is a `Jasper` type row in `stretchy_report`.
- `officeId = 1` means all offices. Rows are limited to the user's office hierarchy.
- Rows come only from accounts that have journal entries in the date range. The layout is flat: one group per currency, then one group per classification (Assets, Liabilities, Equity, Income, Expenses).
- Labels are English only, the page is portrait, and the account name is `gl.name`.
- The BS shows a "Difference (profit or loss not yet closed to equity)" row instead of a net income line.
- The TB sums movements in `startDate`–`endDate`, not cumulative balances. It puts the net amount in a fixed column by classification, so a debit-nature account with a credit balance shows as a negative debit.

## Gap summary

| Area | Current reports | Workbook needs | Gap |
|---|---|---|---|
| Rows | Only accounts with entries in range, flat by classification | Full chart of accounts with header rows and subtotals | Large |
| Currency | One stacked section per currency | USD and KHR side by side in columns | Medium (SQL pivot) |
| IS periods | One `startDate`–`endDate` range | Current month and YTD columns | Medium |
| Khmer account names | Not stored | English and Khmer per account | Schema change |
| Base USD (TB) | None | KHR converted into a USD debit/credit pair | Needs conversion rule |
| BS equity | "Difference" row | Probably net income / retained earnings line | Needs decision |
| TB basis | Period movements | Probably cumulative balances | Needs decision |
| TB columns | Fixed column by classification | Net amount on the positive side | Fix during rewrite |
| Khmer font | Battambang already registered (`jasperreports_extension.properties`) | Khmer text in PDF | None, reuse existing pattern |
| Page | A4 portrait | 4 (IS) or 6 (TB) amount columns plus two name columns | Landscape needed |

## IS — Income Statement

### Observed in the workbook

- Header shows branch and date range.
- Account rows: account code, English and Khmer descriptions, `Y`/`N` flag.
- Amount columns: current month (USD, KHR) and year-to-date (USD, KHR). The YTD area also has an `Old USD` heading of unknown meaning.
- Hierarchical list: category rows, account rows, section totals, `Net Income Before Taxes`, `Net Income`.

### Development notes

- Replace `startDate`/`endDate` with a single period-end date if finance agrees. Derive the month start and the YTD start from it in SQL.
- No fiscal-year start is configured anywhere in the system. YTD needs a rule: calendar year, or a new configuration value.
- Keep current-month and YTD as separate measures. Keep the currency in every column label. Do not add USD and KHR together without an agreed conversion rule.
- `Net Income Before Taxes` needs a way to identify tax expense accounts (a GL code range, a tag, or a fixed list). Decide which.

## BS — Balance Sheet

### Observed in the workbook

- Sections: Assets, Liabilities, Owner's Equity, with sub-sections such as Current Assets.
- Account rows: code, bilingual descriptions, `Y`/`N` flag.
- Amount columns: USD and KHR balances.
- Branch and date are linked to the IS sheet.

### Development notes

- As-of report: cumulative balances up to `endDate`. This matches the current query.
- Income and expenses that have not been closed to equity currently show as a "Difference" row. Decide whether to show a computed "Current year net income" line inside equity instead, so the sheet balances.
- If base USD columns are added, converting at a single closing rate will not balance in USD without a translation-difference line.

## TB — Trial Balance

### Observed in the workbook

- Account rows: code, bilingual descriptions, `Y`/`N` flag.
- Debit and credit columns for KHR and USD, plus a `Base - USD` debit/credit pair.
- An `OK` marker formula that is true when base USD debit plus credit is positive.
- Five footer formulas reference an external workbook (`[22]IS`). Those will not exist in the Jasper report.

### Development notes

- Confirm whether the TB shows period movements (current behaviour) or cumulative balances as of `endDate`. A TB used to check the BS is normally cumulative.
- Show each account's net amount in the Debit column if positive debit-nature, otherwise in the Credit column, whatever its classification.
- The workbook's `OK` formula only tests that a row is non-zero. If a control is wanted, use "total debits = total credits" per currency and in base USD, shown in the footer.
- Replace the external `[22]IS` footer references with values computed in the report, or drop them.

## Decisions answered from the code

1. **Data source.** `acc_gl_journal_entry` joined to `acc_gl_account`, with SQL embedded in each jrxml and run through `stretchy_report`. Keep this pattern. Do not build one normalized dataset with a `reportType` field: no other report here uses one, and the three reports need different period logic.
2. **The `Y`/`N` flag.** Very likely `acc_gl_account.account_usage` (1 = detail, 2 = header). Finance to confirm.
3. **Parent balances and subtotals.** Journal entries post only to detail accounts. Roll up header balances in SQL through `acc_gl_account.hierarchy` (`child.hierarchy LIKE CONCAT(parent.hierarchy, '%')`) or `parent_id`. Do not derive totals from layout or formulas.
4. **Zero-balance accounts (mechanics).** They are dropped today because the queries start from journal entries. To show them, start from `acc_gl_account` and LEFT JOIN aggregated entries. Whether to show them is still a finance decision (below).

## Decisions still open (finance)

1. **IS periods.** Is the input a single period-end date? Is YTD from the calendar year start or a fiscal year start (which date)?
2. **`Old USD`.** What does it mean, and should it appear?
3. **Base USD conversion** (TB, and BS if wanted). `acc_daily_spot_rate` stores one rate per (office, currency, date) with `spot_rate`, `buying_rate` and `selling_rate`. Decide:
   - which rate column to use;
   - the closing rate on `endDate`, or the historical rate of each entry date;
   - which office's rate to use when the report covers all offices;
   - what to do when no rate exists for the date (fail, or use the latest earlier rate);
   - which direction the KHR rate is stored in (KHR per USD or USD per KHR).
4. **BS equity.** Show a computed current-year net income line, or keep the "Difference" row?
5. **TB basis.** Period movements or cumulative balances?
6. **Zero-balance accounts.** Show them or hide them? Separately for header and detail rows?
7. **`OK` indicator.** Needed? If so, use the debit = credit rule above?
8. **Tax accounts.** How to identify them for `Net Income Before Taxes`.
9. **Signatures.** Are preparer and approver names, titles and signatures needed? The report already has the current user's name (`currentUserName`). Approver details have no source in the system today.
10. **Output.** PDF only, or also Excel? Khmer and English on the same page, or a language parameter?

## Gaps outside the reports

- **Khmer account names have no column.** `acc_gl_account` has `name` (`VARCHAR(45)`) and `description` only. Add a `name_kh` column with a Liquibase changeset, and update the `GLAccount` entity, `GLAccountData` (every factory method and every RowMapper that builds it), the JSON input params, deserializer and API. Also check that 45 characters fits the English names in the workbook.
- **Display order.** No order column exists. Either confirm that sorting by `gl_code` gives the workbook order, or add a `display_order` column in the same changeset.
- **Chart of accounts setup.** The workbook's account list has to exist in `acc_gl_account` with the right headers, parents and Khmer names. Plan a data load (the existing GL account bulk import can be extended for `name_kh`).

## Rendering notes

- Use A4 landscape for IS and TB. BS may fit portrait with two amount columns.
- For Khmer text in PDF, copy from `reports/loan-repayment-schedule-khmer.jrxml`: the `Battambang` font and the `net.sf.jasperreports.export.pdf.glyph.renderer.blocks` = `khmer` property. Without that property Khmer renders incorrectly.
- Keep static bilingual labels in the template (or resource bundles). Account names come from data.
- Repeat column headers on every page, allow long descriptions to wrap, and use one number format for all amounts.

## Work plan

1. **Finance decisions.** Resolve the open decisions above.
2. **Schema.** Add `name_kh` (and `display_order` if needed) to `acc_gl_account`. Update the GL account module and bulk import. Load the workbook's chart of accounts.
3. **SQL.** Rewrite the three queries: start from the chart of accounts, roll up through the hierarchy, pivot USD and KHR into columns, add current month and YTD to the IS, and add base USD to the TB.
4. **Layout.** Redesign the three jrxml files: bilingual, landscape, header and detail rows, subtotals, and the TB control footer.
5. **Registration.** Add a new changeset after 0041 for any parameter changes in `stretchy_report_parameter` (0041 has already run, so do not edit it).
6. **Tests.** Extend `JasperAccountingReportsTest` with a multi-currency fixture that includes a header account, a zero-balance account and a missing spot rate.

## Status

Gap analysis complete. Implementation is blocked on the finance decisions above. Steps 2 and 3 can start once decisions 1, 3, 5 and 6 are made.
