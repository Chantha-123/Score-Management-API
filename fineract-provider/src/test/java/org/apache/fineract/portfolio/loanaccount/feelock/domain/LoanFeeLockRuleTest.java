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
package org.apache.fineract.portfolio.loanaccount.feelock.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class LoanFeeLockRuleTest {

    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);

    @BeforeAll
    public static void setUp() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", RoundingMode.HALF_EVEN);
    }

    @AfterAll
    public static void tearDown() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", null);
    }

    @Test
    public void limitsRepaymentToCheckpointBeforeItIsReached() {
        final LoanFeeLockRule rule = rule(12, 2, 4, Collections.emptySet());

        assertEquals(4, rule.getOpenCheckpoint());
        assertFalse(rule.isLocked());
        assertEquals(0, new BigDecimal("200").compareTo(rule.getMaximumRepayment().getAmount()));
        assertEquals(0, new BigDecimal("1000").compareTo(rule.getTotalOutstanding().getAmount()));
    }

    @Test
    public void locksAfterFourthInstallmentUntilCleared() {
        assertTrue(rule(12, 4, 4, Collections.emptySet()).isLocked());

        final LoanFeeLockRule cleared = rule(12, 4, 4, Set.of(4));
        assertFalse(cleared.isLocked());
        assertEquals(8, cleared.getOpenCheckpoint());
    }

    @Test
    public void locksAgainAfterEighthInstallment() {
        final LoanFeeLockRule rule = rule(12, 8, 4, Set.of(4));

        assertTrue(rule.isLocked());
        assertEquals(8, rule.getOpenCheckpoint());
    }

    @Test
    public void lastInstallmentNeverNeedsAFee() {
        assertNull(rule(12, 11, 4, Set.of(4, 8)).getOpenCheckpoint());
        assertNull(rule(4, 3, 4, Collections.emptySet()).getOpenCheckpoint());
    }

    @Test
    public void loanAlreadyRepaidPastCheckpointIsNotHeldBack() {
        final LoanFeeLockRule rule = rule(12, 6, 4, Collections.emptySet());

        assertEquals(8, rule.getOpenCheckpoint());
        assertFalse(rule.isLocked());
    }

    @Test
    public void zeroIntervalDisablesTheLock() {
        assertNull(rule(12, 4, 0, Collections.emptySet()).getOpenCheckpoint());
    }

    private LoanFeeLockRule rule(final int total, final int paid, final int interval, final Set<Integer> cleared) {
        final List<LoanRepaymentScheduleInstallment> installments = new ArrayList<>();
        for (int number = 1; number <= total; number++) {
            final LocalDate dueDate = LocalDate.of(2026, number, 1);
            final LoanRepaymentScheduleInstallment installment = new LoanRepaymentScheduleInstallment(null, number, dueDate.minusMonths(1),
                    dueDate, BigDecimal.valueOf(100), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, null);
            if (number <= paid) {
                installment.payPrincipalComponent(dueDate, Money.of(USD, BigDecimal.valueOf(100)));
            }
            installments.add(installment);
        }
        return new LoanFeeLockRule(installments, USD, interval, cleared);
    }
}
