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

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;

/**
 * Works out which installment, if any, currently requires a fee before repayments may go past it. Every
 * {@code interval}-th installment is a checkpoint, except the last installment of the loan.
 */
public final class LoanFeeLockRule {

    private final List<LoanRepaymentScheduleInstallment> installments;
    private final MonetaryCurrency currency;
    private final Integer openCheckpoint;

    public LoanFeeLockRule(final List<LoanRepaymentScheduleInstallment> installments, final MonetaryCurrency currency, final int interval,
            final Collection<Integer> clearedCheckpoints) {
        this.installments = installments.stream().sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber))
                .collect(Collectors.toList());
        this.currency = currency;
        this.openCheckpoint = findOpenCheckpoint(interval, clearedCheckpoints);
    }

    private Integer findOpenCheckpoint(final int interval, final Collection<Integer> clearedCheckpoints) {
        if (interval <= 0 || this.installments.isEmpty()) {
            return null;
        }
        final int lastInstallment = this.installments.get(this.installments.size() - 1).getInstallmentNumber();
        for (int checkpoint = interval; checkpoint < lastInstallment; checkpoint += interval) {
            // a loan already repaid past the checkpoint (before this feature or while it was disabled) is not held back
            if (!clearedCheckpoints.contains(checkpoint) && !isRepaidPast(checkpoint)) {
                return checkpoint;
            }
        }
        return null;
    }

    /**
     * @return the next checkpoint whose fee is neither paid nor waived, or null when there is none
     */
    public Integer getOpenCheckpoint() {
        return this.openCheckpoint;
    }

    /**
     * @return true when every installment up to the open checkpoint is fully paid, so the fee is due now
     */
    public boolean isLocked() {
        return this.openCheckpoint != null && this.installments.stream().filter(i -> i.getInstallmentNumber() <= this.openCheckpoint)
                .allMatch(LoanRepaymentScheduleInstallment::isObligationsMet);
    }

    /**
     * @return the most that can be repaid before the open checkpoint's fee is needed
     */
    public Money getMaximumRepayment() {
        return outstandingUpTo(this.openCheckpoint == null ? Integer.MAX_VALUE : this.openCheckpoint);
    }

    public Money getTotalOutstanding() {
        return outstandingUpTo(Integer.MAX_VALUE);
    }

    /**
     * Only principal and interest count: the checkpoint fee itself is booked on a later installment.
     */
    public boolean isRepaidPast(final int checkpoint) {
        return this.installments.stream().filter(i -> i.getInstallmentNumber() > checkpoint)
                .anyMatch(i -> i.getPrincipalCompleted(this.currency).plus(i.getInterestPaid(this.currency)).isGreaterThanZero());
    }

    private Money outstandingUpTo(final int installmentNumber) {
        Money total = Money.zero(this.currency);
        for (final LoanRepaymentScheduleInstallment installment : this.installments) {
            if (installment.getInstallmentNumber() <= installmentNumber) {
                total = total.plus(installment.getTotalOutstanding(this.currency));
            }
        }
        return total;
    }
}
