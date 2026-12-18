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
package org.apache.fineract.accounting.unrealizedgainloss.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.glaccount.domain.GLAccountRepository;
import org.apache.fineract.accounting.glaccount.domain.GLAccountType;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryType;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRate;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRateRepository;
import org.apache.fineract.accounting.unrealizedgainloss.domain.UnrealizedGainLoss;
import org.apache.fineract.accounting.unrealizedgainloss.domain.UnrealizedGainLossRepository;
import org.apache.fineract.accounting.unrealizedgainloss.exception.UnrealizedGainLossAccountException;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.domain.OrganisationCurrencyRepositoryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * For a day D on which the KHR spot rate changed, each KHR asset, liability and equity account gains or loses, in USD,
 * {@code net debit balance at the close of D-1 x (1 / rate of D - 1 / rate of D-1)}. Days without a rate keep the last
 * one, so the change is taken on the next day that has a rate.
 */
@Service
@RequiredArgsConstructor
public class UnrealizedGainLossRevaluationServiceImpl implements UnrealizedGainLossRevaluationService {

    static final String KHR = "KHR";
    static final String USD = "USD";

    /** Equivalence Foreign Exchange Position Account – USD */
    static final String POSITION_GL_CODE = "296602";
    /** Gains from Foreign Exchange Currency Translation – USD */
    static final String GAIN_GL_CODE = "52140201";
    /** Loss on Foreign Exchange Currency Translation – USD */
    static final String LOSS_GL_CODE = "63150228";

    /** The KHR side of exchanges and conversions: revaluing them would cancel the exposure they balance */
    static final Set<String> EXCLUDED_GL_CODES = Set.of("296601", "296801", "386001", "386101");

    private static final int RATE_SCALE = 12;
    private static final DateTimeFormatter TRANSACTION_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    private final UnrealizedGainLossRepository unrealizedGainLossRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final GLAccountRepository glAccountRepository;
    private final DailySpotRateRepository dailySpotRateRepository;
    private final OrganisationCurrencyRepositoryWrapper organisationCurrencyRepository;

    @Transactional
    @Override
    public void revalue(final GLClosure glClosure, final LocalDate previousClosingDate) {
        final List<DailySpotRate> rates = this.dailySpotRateRepository
                .findByOfficeIdAndCurrencyCodeAndRateDateLessThanEqualOrderByRateDateAsc(glClosure.getOffice().getId(), KHR,
                        glClosure.getClosingDate());
        if (rates.isEmpty()) {
            return;
        }
        final int usdDecimals = this.organisationCurrencyRepository.findOneWithNotFoundDetection(USD).toMonetaryCurrency()
                .getDigitsAfterDecimal();

        // the first rate the branch ever had is where the revaluation starts, so it has no gain or loss of its own
        BigDecimal previousRate = null;
        for (final DailySpotRate rate : rates) {
            final BigDecimal currentRate = rate.getSpotRate();
            final boolean inClosure = previousClosingDate == null || rate.getRateDate().isAfter(previousClosingDate);
            if (inClosure && previousRate != null && previousRate.compareTo(currentRate) != 0) {
                revalueDay(glClosure, rate.getRateDate(), previousRate, currentRate, usdDecimals);
            }
            previousRate = currentRate;
        }
    }

    @Transactional
    @Override
    public void reverse(final GLClosure glClosure) {
        final List<UnrealizedGainLoss> revaluations = this.unrealizedGainLossRepository.findByGlClosureId(glClosure.getId());
        for (final UnrealizedGainLoss revaluation : revaluations) {
            reverseJournal(revaluation.getTransactionId());
        }
        this.unrealizedGainLossRepository.deleteAll(revaluations);
        this.unrealizedGainLossRepository.flush();
    }

    private void revalueDay(final GLClosure glClosure, final LocalDate date, final BigDecimal previousRate, final BigDecimal currentRate,
            final int usdDecimals) {
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        final UnrealizedGainLoss revaluation = UnrealizedGainLoss.newRevaluation(glClosure, date, KHR, previousRate, currentRate);

        for (final Map.Entry<String, BigDecimal> balance : retrieveKhrBalances(glClosure.getOffice().getId(), date.minusDays(1))
                .entrySet()) {
            final BigDecimal netDebit = balance.getValue();
            final BigDecimal amount = netDebit.divide(currentRate, RATE_SCALE, roundingMode)
                    .subtract(netDebit.divide(previousRate, RATE_SCALE, roundingMode)).setScale(usdDecimals, roundingMode);
            if (amount.signum() != 0) {
                revaluation.addDetail(this.glAccountRepository.findOneByGlCode(balance.getKey()).orElseThrow(), netDebit, amount);
            }
        }

        if (revaluation.getAmount().signum() != 0) {
            revaluation.recordTransaction(post(glClosure, revaluation));
        }
        this.unrealizedGainLossRepository.saveAndFlush(revaluation);
    }

    /** Net debit balance in KHR per GL code at the close of the given date, without the position accounts */
    private Map<String, BigDecimal> retrieveKhrBalances(final Long officeId, final LocalDate toDate) {
        final List<Object[]> totals = this.journalEntryRepository.sumAmountsByGlCodeAndEntryType(officeId, KHR, toDate,
                List.of(GLAccountType.ASSET.getValue(), GLAccountType.LIABILITY.getValue(), GLAccountType.EQUITY.getValue()));

        final Map<String, BigDecimal> netDebits = new TreeMap<>();
        for (final Object[] total : totals) {
            final String glCode = (String) total[0];
            if (EXCLUDED_GL_CODES.contains(glCode)) {
                continue;
            }
            final BigDecimal amount = (BigDecimal) total[2];
            final boolean debit = JournalEntryType.DEBIT.getValue().equals(total[1]);
            netDebits.merge(glCode, debit ? amount : amount.negate(), BigDecimal::add);
        }
        netDebits.values().removeIf(netDebit -> netDebit.signum() == 0);
        return netDebits;
    }

    private String post(final GLClosure glClosure, final UnrealizedGainLoss revaluation) {
        final boolean gain = revaluation.getAmount().signum() > 0;
        final GLAccount position = findAccount(POSITION_GL_CODE);
        final GLAccount gainOrLoss = findAccount(gain ? GAIN_GL_CODE : LOSS_GL_CODE);

        final String transactionId = "UGL" + glClosure.getId() + "-" + revaluation.getRevaluationDate().format(TRANSACTION_DATE_FORMAT);
        final String description = "Unrealized KHR exchange " + (gain ? "gain" : "loss") + ", spot rate "
                + revaluation.getPreviousRate().stripTrailingZeros().toPlainString() + " to "
                + revaluation.getCurrentRate().stripTrailingZeros().toPlainString();
        final BigDecimal amount = revaluation.getAmount().abs();
        final GLAccount debit = gain ? position : gainOrLoss;
        final GLAccount credit = gain ? gainOrLoss : position;

        save(createEntry(glClosure.getOffice(), debit, transactionId, revaluation.getRevaluationDate(), JournalEntryType.DEBIT, amount,
                description));
        save(createEntry(glClosure.getOffice(), credit, transactionId, revaluation.getRevaluationDate(), JournalEntryType.CREDIT, amount,
                description));
        return transactionId;
    }

    private GLAccount findAccount(final String glCode) {
        return this.glAccountRepository.findOneByGlCode(glCode).filter(account -> !account.isDisabled() && account.isDetailAccount())
                .orElseThrow(() -> new UnrealizedGainLossAccountException(glCode));
    }

    private void reverseJournal(final String transactionId) {
        if (transactionId == null) {
            return;
        }
        for (final JournalEntry entry : this.journalEntryRepository.findByTransactionIdAndReversedFalse(transactionId)) {
            final JournalEntryType reversalType = entry.isDebitEntry() ? JournalEntryType.CREDIT : JournalEntryType.DEBIT;
            final JournalEntry reversal = createEntry(entry.getOffice(), entry.getGlAccount(), transactionId + "R",
                    entry.getTransactionDate(), reversalType, entry.getAmount(), "Reversal of " + transactionId + ", closure deleted");
            save(reversal);
            entry.setReversed(true);
            entry.setReversalJournalEntry(reversal);
            save(entry);
        }
    }

    private void save(final JournalEntry entry) {
        this.journalEntryRepository.saveAndFlush(entry);
    }

    private static JournalEntry createEntry(final Office office, final GLAccount account, final String transactionId, final LocalDate date,
            final JournalEntryType type, final BigDecimal amount, final String description) {
        return JournalEntry.createNew(office, null, account, USD, transactionId, false, date, type, amount, description, null, null, null,
                null, null, null, null);
    }
}
