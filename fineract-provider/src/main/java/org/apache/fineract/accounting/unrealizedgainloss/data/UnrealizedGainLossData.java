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
import java.time.LocalDate;
import java.util.List;

/**
 * Immutable object representing the unrealized exchange gain (positive amount) or loss (negative amount) of one branch
 * and day, in USD.
 *
 * Note: no getter/setters required as google-gson will produce json from fields of object.
 */
public class UnrealizedGainLossData implements Serializable {

    private final Long id;
    private final Long officeId;
    private final String officeName;
    private final Long glClosureId;
    private final LocalDate closingDate;
    private final LocalDate revaluationDate;
    private final String currencyCode;
    private final BigDecimal previousRate;
    private final BigDecimal currentRate;
    private final BigDecimal amount;
    private final String transactionId;
    private final List<UnrealizedGainLossDetailData> details;

    public UnrealizedGainLossData(final Long id, final Long officeId, final String officeName, final Long glClosureId,
            final LocalDate closingDate, final LocalDate revaluationDate, final String currencyCode, final BigDecimal previousRate,
            final BigDecimal currentRate, final BigDecimal amount, final String transactionId,
            final List<UnrealizedGainLossDetailData> details) {
        this.id = id;
        this.officeId = officeId;
        this.officeName = officeName;
        this.glClosureId = glClosureId;
        this.closingDate = closingDate;
        this.revaluationDate = revaluationDate;
        this.currencyCode = currencyCode;
        this.previousRate = previousRate;
        this.currentRate = currentRate;
        this.amount = amount;
        this.transactionId = transactionId;
        this.details = details;
    }

    /** The same revaluation with its per-account details */
    public UnrealizedGainLossData withDetails(final List<UnrealizedGainLossDetailData> accountDetails) {
        return new UnrealizedGainLossData(this.id, this.officeId, this.officeName, this.glClosureId, this.closingDate, this.revaluationDate,
                this.currencyCode, this.previousRate, this.currentRate, this.amount, this.transactionId, accountDetails);
    }

    public Long getId() {
        return this.id;
    }

    public Long getOfficeId() {
        return this.officeId;
    }

    public LocalDate getRevaluationDate() {
        return this.revaluationDate;
    }

    public BigDecimal getAmount() {
        return this.amount;
    }

    public String getTransactionId() {
        return this.transactionId;
    }

    public List<UnrealizedGainLossDetailData> getDetails() {
        return this.details;
    }
}
