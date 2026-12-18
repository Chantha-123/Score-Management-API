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
package org.apache.fineract.accounting.unrealizedgainloss.service;

import java.time.LocalDate;
import org.apache.fineract.accounting.closure.domain.GLClosure;

/** Revalues the KHR asset, liability and equity balances of a branch in USD when its accounting is closed */
public interface UnrealizedGainLossRevaluationService {

    /**
     * Posts the unrealised exchange gain or loss of every day after the previous closure, up to and including the
     * closing date, on which the KHR spot rate changed.
     *
     * @param previousClosingDate
     *            closing date of the branch's previous closure, or null when it has none
     */
    void revalue(GLClosure glClosure, LocalDate previousClosingDate);

    /** Reverses the journals the closure posted and removes its revaluations */
    void reverse(GLClosure glClosure);
}
