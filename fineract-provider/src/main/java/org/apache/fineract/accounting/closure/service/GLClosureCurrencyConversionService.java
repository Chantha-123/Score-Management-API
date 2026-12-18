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
package org.apache.fineract.accounting.closure.service;

import org.apache.fineract.accounting.closure.domain.GLClosure;

public interface GLClosureCurrencyConversionService {

    /**
     * Moves the KHR income and expenses of the branch that are not converted yet, up to the closing date, to their USD
     * accounts at the spot rate of the closing date, and records the rate and journals on the closure.
     */
    void convertIncomeAndExpenses(GLClosure glClosure);

    /** Reverses the journals posted by {@link #convertIncomeAndExpenses(GLClosure)}. */
    void reverseConversion(GLClosure glClosure);
}
