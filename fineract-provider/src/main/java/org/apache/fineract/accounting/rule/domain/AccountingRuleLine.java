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
package org.apache.fineract.accounting.rule.domain;

import java.math.BigDecimal;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryType;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

/**
 * One fixed GL account line of a multi-line accounting rule (journal entry template), with an optional default amount.
 */
@Entity
@Table(name = "acc_accounting_rule_line", uniqueConstraints = {
        @UniqueConstraint(columnNames = { "acc_rule_id", "gl_account_id",
                "acc_type_enum" }, name = "uq_acc_accounting_rule_line_rule_account_type") })
public class AccountingRuleLine extends AbstractPersistableCustom {

    @ManyToOne(optional = false)
    @JoinColumn(name = "acc_rule_id", nullable = false)
    private AccountingRule accountingRule;

    @ManyToOne(optional = false)
    @JoinColumn(name = "gl_account_id", nullable = false)
    private GLAccount glAccount;

    @Column(name = "acc_type_enum", nullable = false)
    private Integer accountType;

    @Column(name = "default_amount", scale = 6, precision = 19, nullable = true)
    private BigDecimal defaultAmount;

    @Column(name = "line_order", nullable = false)
    private Integer lineOrder;

    protected AccountingRuleLine() {}

    private AccountingRuleLine(final AccountingRule accountingRule, final GLAccount glAccount, final JournalEntryType type,
            final BigDecimal defaultAmount, final Integer lineOrder) {
        this.accountingRule = accountingRule;
        this.glAccount = glAccount;
        this.accountType = type.getValue();
        this.defaultAmount = defaultAmount;
        this.lineOrder = lineOrder;
    }

    public static AccountingRuleLine create(final AccountingRule accountingRule, final GLAccount glAccount, final JournalEntryType type,
            final BigDecimal defaultAmount, final Integer lineOrder) {
        return new AccountingRuleLine(accountingRule, glAccount, type, defaultAmount, lineOrder);
    }

    public GLAccount getGlAccount() {
        return this.glAccount;
    }

    public BigDecimal getDefaultAmount() {
        return this.defaultAmount;
    }

    public Integer getLineOrder() {
        return this.lineOrder;
    }

    public boolean isType(final JournalEntryType type) {
        return type.getValue().equals(this.accountType);
    }
}
