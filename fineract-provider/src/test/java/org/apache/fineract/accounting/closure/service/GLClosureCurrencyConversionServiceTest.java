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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.closure.exception.GLClosureConversionException;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.glaccount.domain.GLAccountRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRate;
import org.apache.fineract.accounting.spotrate.domain.DailySpotRateRepository;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.domain.OrganisationCurrency;
import org.apache.fineract.organisation.office.domain.OrganisationCurrencyRepositoryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class GLClosureCurrencyConversionServiceTest {

    private static final LocalDate CLOSING_DATE = LocalDate.of(2026, 12, 17);
    private static final int CREDIT = 1;
    private static final int DEBIT = 2;
    private static final int INCOME = 4;
    private static final int EXPENSE = 5;

    private final JournalEntryRepository journalEntries = mock(JournalEntryRepository.class);
    private final GLAccountRepository accounts = mock(GLAccountRepository.class);
    private final DailySpotRateRepository rates = mock(DailySpotRateRepository.class);
    private final OrganisationCurrencyRepositoryWrapper currencies = mock(OrganisationCurrencyRepositoryWrapper.class);
    private final GLClosureCurrencyConversionServiceImpl service = new GLClosureCurrencyConversionServiceImpl(journalEntries, accounts,
            rates, currencies);

    private final List<JournalEntry> saved = new ArrayList<>();
    private final List<Object[]> totals = new ArrayList<>();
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
        lenient().when(journalEntries.sumAmountsByGlCodeAndEntryType(eq(1L), eq("KHR"), eq(CLOSING_DATE), any())).thenReturn(totals);
        lenient().when(journalEntries.saveAndFlush(any(JournalEntry.class))).thenAnswer(call -> {
            final JournalEntry entry = call.getArgument(0);
            if (!saved.contains(entry)) {
                saved.add(entry);
            }
            return entry;
        });
        account("296801", 1, false);
        account("296802", 1, false);
        account("51110101", INCOME, false);
        account("51110201", INCOME, false);
        account("51110102", INCOME, false);
        account("51110202", INCOME, false);
        account("61110101", EXPENSE, false);
        account("61110201", EXPENSE, false);
        rate("4100");
    }

    @AfterEach
    public void tearDown() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", null);
    }

    @Test
    public void movesIncomeAndExpensesToTheirUsdAccounts() {
        total("51110101", CREDIT, "4100000");
        total("61110101", DEBIT, "410000");

        service.convertIncomeAndExpenses(closure);

        assertEquals(List.of("FXK7 KHR 51110101 D4100000", "FXU7 USD 51110201 C1000.00", "FXK7 KHR 61110101 C410000",
                "FXU7 USD 61110201 D100.00", "FXK7 KHR 296801 C3690000", "FXU7 USD 296802 D900.00"), lines());
        assertTrue(saved.stream().allMatch(entry -> CLOSING_DATE.equals(entry.getTransactionDate())));
        assertEquals(0, new BigDecimal("4100").compareTo(closure.getExchangeRate()));
        assertEquals("FXK7", closure.getKhrTransactionId());
        assertEquals("FXU7", closure.getUsdTransactionId());
    }

    @Test
    public void roundsEachAccountAndKeepsBothJournalsBalanced() {
        total("51110101", CREDIT, "10000");
        total("51110102", CREDIT, "10000");

        service.convertIncomeAndExpenses(closure);

        // 10,000 / 4,100 = 2.4390, so the position takes 4.88 and not 20,000 / 4,100 = 4.878
        assertTrue(lines().contains("FXU7 USD 51110201 C2.44"));
        assertTrue(lines().contains("FXU7 USD 296802 D4.88"));
        assertTrue(lines().contains("FXK7 KHR 296801 C20000"));
    }

    @Test
    public void clearsKhrThatRoundsToZeroUsdWithoutAnEmptyUsdJournal() {
        total("51110101", CREDIT, "10");

        service.convertIncomeAndExpenses(closure);

        assertEquals(List.of("FXK7 KHR 51110101 D10", "FXK7 KHR 296801 C10"), lines());
        assertNull(closure.getUsdTransactionId());
    }

    @Test
    public void handlesIncomeThatIsNetReversed() {
        total("51110101", CREDIT, "4100");
        total("51110101", DEBIT, "8200");

        service.convertIncomeAndExpenses(closure);

        assertEquals(List.of("FXK7 KHR 51110101 C4100", "FXU7 USD 51110201 D1.00", "FXK7 KHR 296801 D4100", "FXU7 USD 296802 C1.00"),
                lines());
    }

    @Test
    public void postsNothingWhenEverythingIsAlreadyConverted() {
        total("51110101", CREDIT, "4100");
        total("51110101", DEBIT, "4100.000000");

        service.convertIncomeAndExpenses(closure);

        assertTrue(saved.isEmpty());
        assertNull(closure.getKhrTransactionId());
        assertEquals(0, new BigDecimal("4100").compareTo(closure.getExchangeRate()));
    }

    @Test
    public void refusesWithoutASpotRate() {
        lenient().when(rates.findByOfficeIdAndCurrencyCodeAndRateDate(1L, "KHR", CLOSING_DATE)).thenReturn(Optional.empty());

        assertRefused("error.msg.glclosure.conversion.spot.rate.missing");
    }

    @Test
    public void refusesWithoutAUsableUsdAccount() {
        total("51110101", CREDIT, "4100");
        account("51110201", INCOME, true);
        assertRefused("error.msg.glclosure.conversion.usd.account.invalid");

        account("51110201", EXPENSE, false);
        assertRefused("error.msg.glclosure.conversion.usd.account.invalid");
    }

    @Test
    public void refusesKhrBalanceOnANonKhrAccount() {
        total("51110201", CREDIT, "4100");

        assertRefused("error.msg.glclosure.conversion.account.not.khr");
    }

    @Test
    public void refusesWithoutThePositionAccount() {
        total("51110101", CREDIT, "4100");
        account("296802", 1, true);

        assertRefused("error.msg.glclosure.conversion.exchange.account.invalid");
    }

    @Test
    public void reversesTheConversion() {
        total("51110101", CREDIT, "4100");
        service.convertIncomeAndExpenses(closure);
        final List<JournalEntry> posted = new ArrayList<>(saved);
        for (final String id : List.of("FXK7", "FXU7")) {
            lenient().when(journalEntries.findByTransactionIdAndReversedFalse(id))
                    .thenReturn(posted.stream().filter(entry -> id.equals(entry.getTransactionId())).collect(Collectors.toList()));
        }

        service.reverseConversion(closure);

        assertTrue(posted.stream().allMatch(JournalEntry::isReversed));
        assertEquals(List.of("FXK7R KHR 51110101 C4100", "FXK7R KHR 296801 D4100", "FXU7R USD 51110201 D1.00", "FXU7R USD 296802 C1.00"),
                lines().subList(4, 8));
    }

    private void assertRefused(final String code) {
        final GLClosureConversionException refusal = assertThrows(GLClosureConversionException.class,
                () -> service.convertIncomeAndExpenses(closure));
        assertEquals(code, refusal.getGlobalisationMessageCode());
    }

    private void account(final String glCode, final int type, final boolean disabled) {
        final GLAccount account = mock(GLAccount.class);
        lenient().when(account.getGlCode()).thenReturn(glCode);
        lenient().when(account.getType()).thenReturn(type);
        lenient().when(account.isDisabled()).thenReturn(disabled);
        lenient().when(account.isDetailAccount()).thenReturn(true);
        lenient().when(accounts.findOneByGlCode(glCode)).thenReturn(Optional.of(account));
    }

    private void rate(final String value) {
        final DailySpotRate rate = mock(DailySpotRate.class);
        lenient().when(rate.getSpotRate()).thenReturn(new BigDecimal(value));
        lenient().when(rates.findByOfficeIdAndCurrencyCodeAndRateDate(1L, "KHR", CLOSING_DATE)).thenReturn(Optional.of(rate));
    }

    private void total(final String glCode, final int entryType, final String amount) {
        totals.add(new Object[] { glCode, entryType, new BigDecimal(amount) });
    }

    private List<String> lines() {
        return saved.stream().map(entry -> entry.getTransactionId() + " " + entry.getCurrencyCode() + " " + entry.getGlAccount().getGlCode()
                + " " + (entry.isDebitEntry() ? "D" : "C") + entry.getAmount().toPlainString()).collect(Collectors.toList());
    }
}
