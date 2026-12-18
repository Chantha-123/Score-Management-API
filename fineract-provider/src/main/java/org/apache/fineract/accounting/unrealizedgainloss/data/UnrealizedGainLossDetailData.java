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
package org.apache.fineract.accounting.unrealizedgainloss.data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Immutable object representing the share of one GL account in an unrealized gain/loss.
 *
 * Note: no getter/setters required as google-gson will produce json from fields of object.
 */
public class UnrealizedGainLossDetailData implements Serializable {

    private final Long glAccountId;
    private final String glCode;
    private final String glAccountName;
    private final BigDecimal balance;
    private final BigDecimal amount;

    public UnrealizedGainLossDetailData(final Long glAccountId, final String glCode, final String glAccountName, final BigDecimal balance,
            final BigDecimal amount) {
        this.glAccountId = glAccountId;
        this.glCode = glCode;
        this.glAccountName = glAccountName;
        this.balance = balance;
        this.amount = amount;
    }

    public Long getGlAccountId() {
        return this.glAccountId;
    }

    public String getGlCode() {
        return this.glCode;
    }

    public BigDecimal getAmount() {
        return this.amount;
    }
}
