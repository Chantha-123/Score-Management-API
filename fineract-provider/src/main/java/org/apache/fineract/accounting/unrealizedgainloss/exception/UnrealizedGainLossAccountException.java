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
package org.apache.fineract.accounting.unrealizedgainloss.exception;

import org.apache.fineract.infrastructure.core.exception.AbstractPlatformDomainRuleException;

/**
 * Thrown when the unrealised exchange gain or loss cannot be posted because one of its GL accounts is missing or
 * disabled, so the accounting cannot be closed
 */
public final class UnrealizedGainLossAccountException extends AbstractPlatformDomainRuleException {

    public UnrealizedGainLossAccountException(final String glCode) {
        super("error.msg.unrealizedgainloss.account.invalid",
                "The unrealized exchange gain/loss account " + glCode + " does not exist, is disabled or is a header account", glCode);
    }
}
