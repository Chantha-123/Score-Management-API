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
package org.apache.fineract.portfolio.loanaccount.feelock.service;

import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanCharge;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeCheckpoint;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeCheckpointRepository;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeLockRule;
import org.springframework.stereotype.Service;

/**
 * Enforces the fee that must be paid or waived after every n-th installment before further repayments are accepted.
 */
@Service
@RequiredArgsConstructor
public class LoanFeeLockDomainService {

    private final ConfigurationDomainService configurationDomainService;
    private final LoanFeeCheckpointRepository checkpointRepository;

    public LoanFeeLockRule evaluate(final Loan loan) {
        final List<Integer> cleared = this.checkpointRepository.findByLoanIdOrderByInstallmentNumberAsc(loan.getId()).stream()
                .map(LoanFeeCheckpoint::getInstallmentNumber).collect(Collectors.toList());
        return new LoanFeeLockRule(loan.getRepaymentScheduleInstallments(), loan.getCurrency(),
                this.configurationDomainService.retrieveLoanFeeLockInstallmentInterval(), cleared);
    }

    /**
     * Rejects a repayment that would go past an open checkpoint, unless it settles the whole loan.
     */
    public void validateRepayment(final Loan loan, final Money repaymentAmount, final Money settlementAmount) {
        final LoanFeeLockRule rule = evaluate(loan);
        final Integer checkpoint = rule.getOpenCheckpoint();
        if (checkpoint == null || repaymentAmount.isGreaterThanOrEqualTo(settlementAmount)) {
            return;
        }
        if (rule.isLocked()) {
            throw feeRequired(loan, checkpoint);
        }
        final Money maximum = rule.getMaximumRepayment();
        if (repaymentAmount.isGreaterThan(maximum)) {
            throw new GeneralPlatformDomainRuleException(
                    "error.msg.loan.fee.lock.repayment.exceeds.checkpoint", "A fee is required after installment " + checkpoint
                            + ". The most that can be repaid before that is " + maximum.getAmount().toPlainString() + ".",
                    checkpoint, maximum.getAmount());
        }
    }

    /**
     * Rejects an edit of an earlier repayment that moved money past a checkpoint which was open before the edit.
     */
    public void validateAdjustment(final Loan loan, final Integer checkpointBeforeAdjustment) {
        if (checkpointBeforeAdjustment != null && loan.status().isActive() && evaluate(loan).isRepaidPast(checkpointBeforeAdjustment)) {
            throw feeRequired(loan, checkpointBeforeAdjustment);
        }
    }

    /**
     * @return the checkpoint whose fee is due now, or null when the loan is not locked
     */
    public Integer findLockedCheckpoint(final Loan loan) {
        final LoanFeeLockRule rule = evaluate(loan);
        return rule.isLocked() ? rule.getOpenCheckpoint() : null;
    }

    public void markPaid(final Loan loan, final Integer checkpoint, final LoanCharge loanCharge, final String reason) {
        this.checkpointRepository.saveAndFlush(LoanFeeCheckpoint.paid(loan, checkpoint, loanCharge, reason));
    }

    public void reopenForReversedFee(final LoanCharge loanCharge) {
        this.checkpointRepository.deleteAll(this.checkpointRepository.findByLoanChargeId(loanCharge.getId()));
    }

    public void removeAll(final Loan loan) {
        this.checkpointRepository.deleteAll(this.checkpointRepository.findByLoanIdOrderByInstallmentNumberAsc(loan.getId()));
    }

    private GeneralPlatformDomainRuleException feeRequired(final Loan loan, final Integer checkpoint) {
        return new GeneralPlatformDomainRuleException("error.msg.loan.fee.lock.fee.required",
                "A fee must be paid or waived after installment " + checkpoint + " before the next repayment.", checkpoint, loan.getId());
    }
}
