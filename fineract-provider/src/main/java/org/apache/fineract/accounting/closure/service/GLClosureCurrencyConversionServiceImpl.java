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
package org.apache.fineract.accounting.closure.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.closure.exception.GLClosureConversionException;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.glaccount.domain.GLAccountRepository;
import org.apache.fineract.accounting.glaccount.domain.GLAccountType;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryType;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRate;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRateRepository;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.domain.OrganisationCurrencyRepositoryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GLClosureCurrencyConversionServiceImpl implements GLClosureCurrencyConversionService {

    static final String KHR = "KHR";
    static final String USD = "USD";

    /** Equivalence Foreign Exchange Position Account - Account Conversion */
    static final String KHR_POSITION_GL_CODE = "296801";
    static final String USD_POSITION_GL_CODE = "296802";

    /** The 6th digit of a GL code is its currency: 1 = KHR, 2 = USD */
    private static final int CURRENCY_DIGIT_INDEX = 5;
    private static final char KHR_DIGIT = '1';
    private static final char USD_DIGIT = '2';

    private final JournalEntryRepository journalEntryRepository;
    private final GLAccountRepository glAccountRepository;
    private final DailySpotRateRepository dailySpotRateRepository;
    private final OrganisationCurrencyRepositoryWrapper organisationCurrencyRepository;

    @Transactional
    @Override
    public void convertIncomeAndExpenses(final GLClosure glClosure) {
        final Office office = glClosure.getOffice();
        final LocalDate closingDate = glClosure.getClosingDate();

        final BigDecimal spotRate = this.dailySpotRateRepository.findByOfficeIdAndCurrencyCodeAndRateDate(office.getId(), KHR, closingDate)
                .map(DailySpotRate::getSpotRate).orElseThrow(() -> GLClosureConversionException.spotRateMissing(KHR, closingDate));

        final Map<String, BigDecimal> khrBalances = retrieveUnconvertedKhrBalances(office.getId(), closingDate);
        String khrTransactionId = null;
        String usdTransactionId = null;

        if (!khrBalances.isEmpty()) {
            final int usdDecimals = this.organisationCurrencyRepository.findOneWithNotFoundDetection(USD).toMonetaryCurrency()
                    .getDigitsAfterDecimal();
            final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
            final String description = "KHR income and expenses converted to USD at " + spotRate.stripTrailingZeros().toPlainString();

            final Journal khrJournal = new Journal(office, KHR, "FXK" + glClosure.getId(), closingDate, description);
            final Journal usdJournal = new Journal(office, USD, "FXU" + glClosure.getId(), closingDate, description);

            for (final Map.Entry<String, BigDecimal> khrBalance : khrBalances.entrySet()) {
                final GLAccount khrAccount = this.glAccountRepository.findOneByGlCode(khrBalance.getKey()).orElseThrow();
                final GLAccount usdAccount = findUsdAccount(khrAccount);
                final BigDecimal netCredit = khrBalance.getValue();

                khrJournal.credit(khrAccount, netCredit.negate());
                usdJournal.credit(usdAccount, netCredit.divide(spotRate, usdDecimals, roundingMode));
            }

            // the balancing amount, which also takes up the rounding of the USD lines
            khrJournal.balanceWith(findPositionAccount(KHR_POSITION_GL_CODE));
            usdJournal.balanceWith(findPositionAccount(USD_POSITION_GL_CODE));

            khrTransactionId = khrJournal.postedTransactionId();
            usdTransactionId = usdJournal.postedTransactionId();
        }
        glClosure.recordConversion(spotRate, khrTransactionId, usdTransactionId);
    }

    @Transactional
    @Override
    public void reverseConversion(final GLClosure glClosure) {
        reverseJournal(glClosure.getKhrTransactionId());
        reverseJournal(glClosure.getUsdTransactionId());
    }

    /**
     * Net credit per GL code. Reversed entries are included because their reversals are too, and earlier conversions
     * because they bring the accounts they converted back to zero.
     */
    private Map<String, BigDecimal> retrieveUnconvertedKhrBalances(final Long officeId, final LocalDate closingDate) {
        final List<Object[]> totals = this.journalEntryRepository.sumAmountsByGlCodeAndEntryType(officeId, KHR, closingDate,
                List.of(GLAccountType.INCOME.getValue(), GLAccountType.EXPENSE.getValue()));

        final Map<String, BigDecimal> netCredits = new TreeMap<>();
        for (final Object[] total : totals) {
            final BigDecimal amount = (BigDecimal) total[2];
            final boolean credit = JournalEntryType.CREDIT.getValue().equals(total[1]);
            netCredits.merge((String) total[0], credit ? amount : amount.negate(), BigDecimal::add);
        }
        netCredits.values().removeIf(netCredit -> netCredit.signum() == 0);
        return netCredits;
    }

    private GLAccount findUsdAccount(final GLAccount khrAccount) {
        final String glCode = khrAccount.getGlCode();
        if (glCode.length() <= CURRENCY_DIGIT_INDEX || glCode.charAt(CURRENCY_DIGIT_INDEX) != KHR_DIGIT) {
            throw GLClosureConversionException.notKhrAccount(glCode);
        }
        final String usdGlCode = glCode.substring(0, CURRENCY_DIGIT_INDEX) + USD_DIGIT + glCode.substring(CURRENCY_DIGIT_INDEX + 1);
        return this.glAccountRepository.findOneByGlCode(usdGlCode)
                .filter(account -> !account.isDisabled() && account.isDetailAccount() && account.getType().equals(khrAccount.getType()))
                .orElseThrow(() -> GLClosureConversionException.usdAccountInvalid(glCode, usdGlCode));
    }

    private GLAccount findPositionAccount(final String glCode) {
        return this.glAccountRepository.findOneByGlCode(glCode).filter(account -> !account.isDisabled() && account.isDetailAccount())
                .orElseThrow(() -> GLClosureConversionException.exchangeAccountInvalid(glCode));
    }

    private void reverseJournal(final String transactionId) {
        if (transactionId == null) {
            return;
        }
        for (final JournalEntry entry : this.journalEntryRepository.findByTransactionIdAndReversedFalse(transactionId)) {
            final JournalEntryType reversalType = entry.isDebitEntry() ? JournalEntryType.CREDIT : JournalEntryType.DEBIT;
            final JournalEntry reversal = createEntry(entry.getOffice(), entry.getGlAccount(), entry.getCurrencyCode(), transactionId + "R",
                    entry.getTransactionDate(), reversalType, entry.getAmount(), "Reversal of " + transactionId + ", closure deleted");
            this.journalEntryRepository.saveAndFlush(reversal);
            entry.setReversed(true);
            entry.setReversalJournalEntry(reversal);
            this.journalEntryRepository.saveAndFlush(entry);
        }
    }

    private static JournalEntry createEntry(final Office office, final GLAccount account, final String currencyCode,
            final String transactionId, final LocalDate date, final JournalEntryType type, final BigDecimal amount,
            final String description) {
        return JournalEntry.createNew(office, null, account, currencyCode, transactionId, false, date, type, amount, description, null,
                null, null, null, null, null, null);
    }

    /** The lines of one currency; a negative credit is posted as a debit and a zero one is skipped. */
    @RequiredArgsConstructor
    private final class Journal {

        private final Office office;
        private final String currencyCode;
        private final String transactionId;
        private final LocalDate date;
        private final String description;
        private BigDecimal netCredit = BigDecimal.ZERO;
        private boolean posted = false;

        private void credit(final GLAccount account, final BigDecimal amount) {
            if (amount.signum() == 0) {
                return;
            }
            final JournalEntryType type = amount.signum() > 0 ? JournalEntryType.CREDIT : JournalEntryType.DEBIT;
            GLClosureCurrencyConversionServiceImpl.this.journalEntryRepository.saveAndFlush(createEntry(this.office, account,
                    this.currencyCode, this.transactionId, this.date, type, amount.abs(), this.description));
            this.netCredit = this.netCredit.add(amount);
            this.posted = true;
        }

        private void balanceWith(final GLAccount account) {
            credit(account, this.netCredit.negate());
        }

        private String postedTransactionId() {
            return this.posted ? this.transactionId : null;
        }
    }
}
