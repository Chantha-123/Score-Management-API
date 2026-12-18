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
package org.apache.fineract.portfolio.loanaccount.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.charge.domain.Charge;
import org.apache.fineract.portfolio.charge.domain.ChargeCalculationType;
import org.apache.fineract.portfolio.charge.domain.ChargePaymentMode;
import org.apache.fineract.portfolio.charge.domain.ChargeTimeType;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Tests {@link Loan}.
 */
public class LoanTest {

    /**
     * Tests {@link Loan#getCharges()} with charges.
     */
    @Test
    public void testGetChargesWithCharges() {
        Loan loan = new Loan();
        ReflectionTestUtils.setField(loan, "charges", Collections.singleton(buildLoanCharge()));

        final Collection<LoanCharge> chargeIds = loan.getCharges();

        assertEquals(1, chargeIds.size());
    }

    /**
     * Tests {@link Loan#getCharges()} with no charges.
     */
    @Test
    public void testGetChargesWithNoCharges() {
        final Loan loan = new Loan();

        final Collection<LoanCharge> chargeIds = loan.getCharges();

        assertEquals(0, chargeIds.size());
    }

    /**
     * Tests {@link Loan#getCharges()} with null to make sure NPE is not thrown.
     */
    @Test
    public void testGetChargesWithNull() {
        final Loan loan = new Loan();
        ReflectionTestUtils.setField(loan, "charges", null);

        final Collection<LoanCharge> chargeIds = loan.getCharges();

        assertEquals(0, chargeIds.size());
    }

    /**
     * Fees collected through a charge payment are part of the installments, so they must not reduce the overpaid
     * amount.
     */
    @Test
    public void testOverpaymentCountsChargePayments() {
        ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", RoundingMode.HALF_EVEN);
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 1, 1))));
        try {
            final MonetaryCurrency currency = new MonetaryCurrency("USD", 2, null);
            final LocalDate date = LocalDate.of(2026, 1, 1);
            final LoanProductRelatedDetail detail = mock(LoanProductRelatedDetail.class);
            when(detail.getCurrency()).thenReturn(currency);
            final LoanRepaymentScheduleInstallment installment = new LoanRepaymentScheduleInstallment(null, 1, date.minusMonths(1), date,
                    new BigDecimal(100), BigDecimal.ZERO, new BigDecimal(12), BigDecimal.ZERO, false, null);
            installment.payFeeChargesComponent(date, Money.of(currency, new BigDecimal(12)));
            installment.payPrincipalComponent(date, Money.of(currency, new BigDecimal(100)));

            final Loan loan = new Loan();
            ReflectionTestUtils.setField(loan, "loanRepaymentScheduleDetail", detail);
            ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", List.of(installment));
            ReflectionTestUtils.setField(loan, "loanTransactions",
                    List.of(LoanTransaction.repayment(null, Money.of(currency, new BigDecimal(145)), null, date, null),
                            LoanTransaction.loanPayment(null, null, Money.of(currency, new BigDecimal(12)), null, date, null,
                                    LoanTransactionType.CHARGE_PAYMENT)));

            final Money overpaid = ReflectionTestUtils.invokeMethod(loan, "calculateTotalOverpayment");

            assertEquals(0, new BigDecimal(45).compareTo(overpaid.getAmount()));
        } finally {
            ReflectionTestUtils.setField(MoneyHelper.class, "roundingMode", null);
        }
    }

    /**
     * Builds a new loan charge.
     *
     * @return the {@link LoanCharge}
     */
    private LoanCharge buildLoanCharge() {
        return new LoanCharge(mock(Loan.class), mock(Charge.class), new BigDecimal(100), new BigDecimal(100),
                ChargeTimeType.TRANCHE_DISBURSEMENT, ChargeCalculationType.FLAT, LocalDate.of(2022, 6, 27), ChargePaymentMode.REGULAR, 1,
                new BigDecimal(100));
    }
}
