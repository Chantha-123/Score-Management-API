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
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.FetchType;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

/** The share of one GL account in a day's unrealised gain or loss */
@Entity
@Table(name = "acc_unrealized_gain_loss_detail")
public class UnrealizedGainLossDetail extends AbstractPersistableCustom {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unrealized_gain_loss_id", nullable = false)
    private UnrealizedGainLoss unrealizedGainLoss;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "gl_account_id", nullable = false)
    private GLAccount glAccount;

    /** Net debit balance in KHR at the close of the previous day (negative for a credit balance) */
    @Column(name = "balance", nullable = false, precision = 19, scale = 6)
    private BigDecimal balance;

    @Column(name = "amount", nullable = false, precision = 19, scale = 6)
    private BigDecimal amount;

    protected UnrealizedGainLossDetail() {}

    UnrealizedGainLossDetail(final UnrealizedGainLoss unrealizedGainLoss, final GLAccount glAccount, final BigDecimal balance,
            final BigDecimal amount) {
        this.unrealizedGainLoss = unrealizedGainLoss;
        this.glAccount = glAccount;
        this.balance = balance;
        this.amount = amount;
    }

    public GLAccount getGlAccount() {
        return this.glAccount;
    }

    public BigDecimal getBalance() {
        return this.balance;
    }

    public BigDecimal getAmount() {
        return this.amount;
    }
}
