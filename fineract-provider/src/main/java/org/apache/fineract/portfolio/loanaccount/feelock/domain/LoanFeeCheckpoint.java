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

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.FetchType;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;
import org.apache.fineract.infrastructure.core.domain.AbstractAuditableWithUTCDateTimeCustom;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanCharge;

/**
 * A cleared fee checkpoint: the fee required after the given installment was either paid or waived. A checkpoint
 * without a row is still open and locks further repayments once that installment is fully paid.
 */
@Entity
@Table(name = "m_loan_fee_checkpoint", uniqueConstraints = {
        @UniqueConstraint(columnNames = { "loan_id", "installment_number" }, name = "uq_m_loan_fee_checkpoint_loan_installment") })
public class LoanFeeCheckpoint extends AbstractAuditableWithUTCDateTimeCustom {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_id", nullable = false)
    private Loan loan;

    @Column(name = "installment_number", nullable = false)
    private Integer installmentNumber;

    @Column(name = "status_enum", nullable = false)
    private Integer status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "loan_charge_id")
    private LoanCharge loanCharge;

    @Column(name = "reason", length = 1000)
    private String reason;

    protected LoanFeeCheckpoint() {}

    private LoanFeeCheckpoint(final Loan loan, final Integer installmentNumber, final LoanFeeLockStatus status, final LoanCharge loanCharge,
            final String reason) {
        this.loan = loan;
        this.installmentNumber = installmentNumber;
        this.status = status.getValue();
        this.loanCharge = loanCharge;
        this.reason = reason;
    }

    public static LoanFeeCheckpoint paid(final Loan loan, final Integer installmentNumber, final LoanCharge loanCharge,
            final String reason) {
        return new LoanFeeCheckpoint(loan, installmentNumber, LoanFeeLockStatus.PAID, loanCharge, reason);
    }

    public static LoanFeeCheckpoint waived(final Loan loan, final Integer installmentNumber, final String reason) {
        return new LoanFeeCheckpoint(loan, installmentNumber, LoanFeeLockStatus.WAIVED, null, reason);
    }

    public Integer getInstallmentNumber() {
        return this.installmentNumber;
    }

    public boolean isWaived() {
        return LoanFeeLockStatus.WAIVED.getValue().equals(this.status);
    }
}
