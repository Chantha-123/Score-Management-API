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
package org.apache.fineract.accounting.unrealizedgainloss.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.persistence.CascadeType;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.FetchType;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.OneToMany;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.organisation.office.domain.Office;

/**
 * The unrealised exchange gain (positive) or loss (negative), in USD, on the KHR asset, liability and equity balances
 * of a branch for one day on which the KHR spot rate changed. Made and removed together with the closure that covers
 * the day.
 */
@Entity
@Table(name = "acc_unrealized_gain_loss", uniqueConstraints = {
        @UniqueConstraint(columnNames = { "office_id", "revaluation_date" }, name = "uq_acc_unrealized_gain_loss_office_date") })
public class UnrealizedGainLoss extends AbstractPersistableCustom {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "office_id", nullable = false)
    private Office office;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "gl_closure_id", nullable = false)
    private GLClosure glClosure;

    @Column(name = "revaluation_date", nullable = false)
    private LocalDate revaluationDate;

    @Column(name = "currency_code", nullable = false, length = 3)
    private String currencyCode;

    @Column(name = "previous_rate", nullable = false, precision = 19, scale = 6)
    private BigDecimal previousRate;

    @Column(name = "current_rate", nullable = false, precision = 19, scale = 6)
    private BigDecimal currentRate;

    @Column(name = "amount", nullable = false, precision = 19, scale = 6)
    private BigDecimal amount;

    @Column(name = "transaction_id", length = 50)
    private String transactionId;

    @OneToMany(mappedBy = "unrealizedGainLoss", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<UnrealizedGainLossDetail> details = new ArrayList<>();

    protected UnrealizedGainLoss() {}

    private UnrealizedGainLoss(final GLClosure glClosure, final LocalDate revaluationDate, final String currencyCode,
            final BigDecimal previousRate, final BigDecimal currentRate) {
        this.office = glClosure.getOffice();
        this.glClosure = glClosure;
        this.revaluationDate = revaluationDate;
        this.currencyCode = currencyCode;
        this.previousRate = previousRate;
        this.currentRate = currentRate;
        this.amount = BigDecimal.ZERO;
    }

    public static UnrealizedGainLoss newRevaluation(final GLClosure glClosure, final LocalDate revaluationDate, final String currencyCode,
            final BigDecimal previousRate, final BigDecimal currentRate) {
        return new UnrealizedGainLoss(glClosure, revaluationDate, currencyCode, previousRate, currentRate);
    }

    public void addDetail(final GLAccount glAccount, final BigDecimal balance, final BigDecimal detailAmount) {
        this.details.add(new UnrealizedGainLossDetail(this, glAccount, balance, detailAmount));
        this.amount = this.amount.add(detailAmount);
    }

    public void recordTransaction(final String postedTransactionId) {
        this.transactionId = postedTransactionId;
    }

    public Office getOffice() {
        return this.office;
    }

    public GLClosure getGlClosure() {
        return this.glClosure;
    }

    public LocalDate getRevaluationDate() {
        return this.revaluationDate;
    }

    public String getCurrencyCode() {
        return this.currencyCode;
    }

    public BigDecimal getPreviousRate() {
        return this.previousRate;
    }

    public BigDecimal getCurrentRate() {
        return this.currentRate;
    }

    public BigDecimal getAmount() {
        return this.amount;
    }

    public String getTransactionId() {
        return this.transactionId;
    }

    public List<UnrealizedGainLossDetail> getDetails() {
        return this.details;
    }
}
