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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.glaccount.domain.GLAccountRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRate;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRateRepository;
import org.apache.fineract.accounting.unrealizedgainloss.domain.UnrealizedGainLoss;
import org.apache.fineract.accounting.unrealizedgainloss.domain.UnrealizedGainLossRepository;
import org.apache.fineract.accounting.unrealizedgainloss.exception.UnrealizedGainLossAccountException;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.domain.OrganisationCurrency;
import org.apache.fineract.organisation.office.domain.OrganisationCurrencyRepositoryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class UnrealizedGainLossRevaluationServiceTest {

    private static final LocalDate PREVIOUS_CLOSING = LocalDate.of(2026, 12, 14);
    private static final LocalDate CLOSING_DATE = LocalDate.of(2026, 12, 17);
    private static final int CREDIT = 1;
    private static final int DEBIT = 2;
    private static final int ASSET = 1;
    private static final int LIABILITY = 2;
    private static final int EQUITY = 3;
    private static final int INCOME = 4;
    private static final int EXPENSE = 5;

    private final UnrealizedGainLossRepository revaluations = mock(UnrealizedGainLossRepository.class);
    private final JournalEntryRepository journalEntries = mock(JournalEntryRepository.class);
    private final GLAccountRepository accounts = mock(GLAccountRepository.class);
    private final DailySpotRateRepository rates = mock(DailySpotRateRepository.class);
    private final OrganisationCurrencyRepositoryWrapper currencies = mock(OrganisationCurrencyRepositoryWrapper.class);
    private final UnrealizedGainLossRevaluationServiceImpl service = new UnrealizedGainLossRevaluationServiceImpl(revaluations,
            journalEntries, accounts, rates, currencies);

    private final List<JournalEntry> saved = new ArrayList<>();
    private final List<UnrealizedGainLoss> savedRevaluations = new ArrayList<>();
    private final List<DailySpotRate> rateList = new ArrayList<>();
    private final Map<LocalDate, List<Object[]>> totalsByDate = new HashMap<>();
    private GLClosure closure;

    @BeforeEach
    public void setUp() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", RoundingMode.HALF_EVEN);
        final Office office = mock(Office.class);
        lenient().when(office.getId()).thenReturn(1L);
        closure = new GLClosure(office, CLOSING_DATE, null);
        ReflectionTestUtils.setField(closure, "id", 7L);

        lenient().when(accounts.findOneByGlCode(anyString())).thenReturn(Optional.empty());
        lenient().when(currencies.findOneWithNotFoundDetection("USD"))
                .thenReturn(new OrganisationCurrency("USD", "US Dollar", 2, null, "currency.USD", "$"));
        lenient().when(rates.findByOfficeIdAndCurrencyCodeAndRateDateLessThanEqualOrderByRateDateAsc(1L, "KHR", CLOSING_DATE))
                .thenReturn(rateList);
        lenient().when(journalEntries.sumAmountsByGlCodeAndEntryType(eq(1L), eq("KHR"), any(LocalDate.class), any()))
                .thenAnswer(call -> totalsByDate.getOrDefault(call.getArgument(2), List.of()));
        lenient().when(journalEntries.saveAndFlush(any(JournalEntry.class))).thenAnswer(call -> {
            final JournalEntry entry = call.getArgument(0);
            if (!saved.contains(entry)) {
                saved.add(entry);
            }
            return entry;
        });
        lenient().when(revaluations.saveAndFlush(any(UnrealizedGainLoss.class))).thenAnswer(call -> {
            savedRevaluations.add(call.getArgument(0));
            return call.getArgument(0);
        });
        account("296602", ASSET, false);
        account("52140201", INCOME, false);
        account("63150228", EXPENSE, false);
        account("10110101", ASSET, false);
        account("30110101", LIABILITY, false);
        account("40020101", EQUITY, false);
        account("386001", LIABILITY, false);
    }

    @AfterEach
    public void tearDown() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", null);
    }

    @Test
    public void postsALossOnKhrAssetsWhenTheRateRises() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "10110101", DEBIT, "4100000");

        service.revalue(closure, PREVIOUS_CLOSING);

        // 4,100,000 KHR was 1,025.00 USD and is now 1,000.00 USD
        assertEquals(List.of("UGL7-20261216 USD 63150228 D25.00", "UGL7-20261216 USD 296602 C25.00"), lines());
        assertTrue(saved.stream().allMatch(entry -> LocalDate.of(2026, 12, 16).equals(entry.getTransactionDate())));
        final UnrealizedGainLoss revaluation = savedRevaluations.get(0);
        assertEquals(0, new BigDecimal("-25.00").compareTo(revaluation.getAmount()));
        assertEquals("UGL7-20261216", revaluation.getTransactionId());
        assertEquals(1, revaluation.getDetails().size());
    }

    @Test
    public void postsAGainOnKhrLiabilitiesAndEquityWhenTheRateRises() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "30110101", CREDIT, "2050000");
        total(LocalDate.of(2026, 12, 15), "40020101", CREDIT, "2050000");

        service.revalue(closure, PREVIOUS_CLOSING);

        assertEquals(List.of("UGL7-20261216 USD 296602 D25.00", "UGL7-20261216 USD 52140201 C25.00"), lines());
        assertEquals(2, savedRevaluations.get(0).getDetails().size());
    }

    @Test
    public void nettedGainAndLossPostsNothingButIsRecorded() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "10110101", DEBIT, "4100000");
        total(LocalDate.of(2026, 12, 15), "30110101", CREDIT, "4100000");

        service.revalue(closure, PREVIOUS_CLOSING);

        assertTrue(saved.isEmpty());
        assertEquals(1, savedRevaluations.size());
        assertNull(savedRevaluations.get(0).getTransactionId());
        assertEquals(2, savedRevaluations.get(0).getDetails().size());
    }

    @Test
    public void revaluesEachRateChangeWithThatDaysOpeningBalanceAndCarriesRatesForward() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 15), "4100");
        rate(LocalDate.of(2026, 12, 16), "4100");
        rate(CLOSING_DATE, "4000");
        total(PREVIOUS_CLOSING, "10110101", DEBIT, "4100000");
        total(LocalDate.of(2026, 12, 16), "10110101", DEBIT, "8200000");

        service.revalue(closure, PREVIOUS_CLOSING);

        // 12-15: 4,100,000 at 4,000 -> 4,100 loses 25.00; 12-16 has the same rate; 12-17: 8,200,000 at 4,100 -> 4,000
        // gains 50.00
        assertEquals(List.of("UGL7-20261215 USD 63150228 D25.00", "UGL7-20261215 USD 296602 C25.00", "UGL7-20261217 USD 296602 D50.00",
                "UGL7-20261217 USD 52140201 C50.00"), lines());
        assertEquals(2, savedRevaluations.size());
    }

    @Test
    public void leavesOutThePositionAccounts() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "10110101", DEBIT, "4100000");
        total(LocalDate.of(2026, 12, 15), "386001", CREDIT, "4100000");

        service.revalue(closure, PREVIOUS_CLOSING);

        assertEquals(List.of("UGL7-20261216 USD 63150228 D25.00", "UGL7-20261216 USD 296602 C25.00"), lines());
    }

    @Test
    public void doesNotRevalueDaysOfThePreviousClosure() {
        rate(LocalDate.of(2026, 12, 13), "4000");
        rate(PREVIOUS_CLOSING, "4100");
        total(LocalDate.of(2026, 12, 13), "10110101", DEBIT, "4100000");

        service.revalue(closure, PREVIOUS_CLOSING);

        assertTrue(saved.isEmpty());
        assertTrue(savedRevaluations.isEmpty());
    }

    @Test
    public void startsAtTheFirstRateWhenThereIsNoPreviousClosure() {
        rate(LocalDate.of(2026, 12, 10), "4000");
        rate(LocalDate.of(2026, 12, 11), "4100");
        total(LocalDate.of(2026, 12, 10), "10110101", DEBIT, "4100000");

        service.revalue(closure, null);

        assertEquals(List.of("UGL7-20261211 USD 63150228 D25.00", "UGL7-20261211 USD 296602 C25.00"), lines());
    }

    @Test
    public void refusesWithoutTheGainOrLossAccount() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "10110101", DEBIT, "4100000");
        account("63150228", EXPENSE, true);

        final UnrealizedGainLossAccountException refusal = assertThrows(UnrealizedGainLossAccountException.class,
                () -> service.revalue(closure, PREVIOUS_CLOSING));
        assertEquals("error.msg.unrealizedgainloss.account.invalid", refusal.getGlobalisationMessageCode());
    }

    @Test
    public void reversesTheJournalsAndRemovesTheRevaluations() {
        rate(PREVIOUS_CLOSING, "4000");
        rate(LocalDate.of(2026, 12, 16), "4100");
        total(LocalDate.of(2026, 12, 15), "10110101", DEBIT, "4100000");
        service.revalue(closure, PREVIOUS_CLOSING);
        final List<JournalEntry> posted = new ArrayList<>(saved);
        lenient().when(journalEntries.findByTransactionIdAndReversedFalse("UGL7-20261216")).thenReturn(posted);
        lenient().when(revaluations.findByGlClosureId(7L)).thenReturn(savedRevaluations);

        service.reverse(closure);

        assertTrue(posted.stream().allMatch(JournalEntry::isReversed));
        assertEquals(List.of("UGL7-20261216R USD 63150228 C25.00", "UGL7-20261216R USD 296602 D25.00"), lines().subList(2, 4));
        verify(revaluations).deleteAll(savedRevaluations);
    }

    private void account(final String glCode, final int type, final boolean disabled) {
        final GLAccount account = mock(GLAccount.class);
        lenient().when(account.getGlCode()).thenReturn(glCode);
        lenient().when(account.getType()).thenReturn(type);
        lenient().when(account.isDisabled()).thenReturn(disabled);
        lenient().when(account.isDetailAccount()).thenReturn(true);
        lenient().when(accounts.findOneByGlCode(glCode)).thenReturn(Optional.of(account));
    }

    private void rate(final LocalDate date, final String value) {
        final DailySpotRate rate = mock(DailySpotRate.class);
        lenient().when(rate.getRateDate()).thenReturn(date);
        lenient().when(rate.getSpotRate()).thenReturn(new BigDecimal(value));
        rateList.add(rate);
    }

    /** A total that counts in the balance at the close of the given date and of every later date */
    private void total(final LocalDate date, final String glCode, final int entryType, final String amount) {
        for (LocalDate day = date; !day.isAfter(CLOSING_DATE); day = day.plusDays(1)) {
            final List<Object[]> dayTotals = totalsByDate.computeIfAbsent(day, key -> new ArrayList<>());
            dayTotals.removeIf(row -> row[0].equals(glCode) && row[1].equals(entryType));
            dayTotals.add(new Object[] { glCode, entryType, new BigDecimal(amount) });
        }
    }

    private List<String> lines() {
        return saved.stream().map(entry -> entry.getTransactionId() + " " + entry.getCurrencyCode() + " " + entry.getGlAccount().getGlCode()
                + " " + (entry.isDebitEntry() ? "D" : "C") + entry.getAmount().toPlainString()).collect(Collectors.toList());
    }
}
