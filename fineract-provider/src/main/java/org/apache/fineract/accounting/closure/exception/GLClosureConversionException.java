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
package org.apache.fineract.accounting.closure.exception;

import java.time.LocalDate;
import org.apache.fineract.infrastructure.core.exception.AbstractPlatformDomainRuleException;

/**
 * Thrown when the KHR income and expenses of a branch cannot be converted to USD, so its accounting cannot be closed
 */
public final class GLClosureConversionException extends AbstractPlatformDomainRuleException {

    private GLClosureConversionException(final String errorCode, final String errorMessage, final Object... args) {
        super(errorCode, errorMessage, args);
    }

    public static GLClosureConversionException spotRateMissing(final String currencyCode, final LocalDate closingDate) {
        return new GLClosureConversionException("error.msg.glclosure.conversion.spot.rate.missing",
                "There is no " + currencyCode + " spot rate for this branch on " + closingDate + ", add it before closing", currencyCode,
                closingDate);
    }

    public static GLClosureConversionException usdAccountInvalid(final String glCode, final String usdGlCode) {
        return new GLClosureConversionException("error.msg.glclosure.conversion.usd.account.invalid",
                "GL account " + glCode + " cannot be converted: no active USD account " + usdGlCode + " of the same type", glCode,
                usdGlCode);
    }

    public static GLClosureConversionException notKhrAccount(final String glCode) {
        return new GLClosureConversionException("error.msg.glclosure.conversion.account.not.khr",
                "GL account " + glCode + " has a KHR balance but is not a KHR account (6th digit 1)", glCode);
    }

    public static GLClosureConversionException exchangeAccountInvalid(final String glCode) {
        return new GLClosureConversionException("error.msg.glclosure.conversion.exchange.account.invalid",
                "The foreign exchange position account " + glCode + " does not exist or is disabled", glCode);
    }
}
