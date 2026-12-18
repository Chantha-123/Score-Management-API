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
package org.apache.fineract.portfolio.loanaccount.feelock.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeCheckpoint;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeCheckpointRepository;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanEventApiJsonValidator;
import org.apache.fineract.portfolio.loanaccount.service.LoanAssembler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LoanFeeLockWritePlatformServiceImpl implements LoanFeeLockWritePlatformService {

    private final LoanEventApiJsonValidator loanEventApiJsonValidator;
    private final LoanAssembler loanAssembler;
    private final LoanFeeLockDomainService feeLockDomainService;
    private final LoanFeeCheckpointRepository checkpointRepository;

    @Transactional
    @Override
    public CommandProcessingResult waiveFee(final Long loanId, final JsonCommand command) {
        this.loanEventApiJsonValidator.validateWaiveFeeLock(command.json());

        final Loan loan = findActiveLoan(loanId);
        final Integer checkpoint = this.feeLockDomainService.findLockedCheckpoint(loan);
        if (checkpoint == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.fee.lock.no.fee.due", "There is no fee due to waive on this loan.",
                    loanId);
        }
        final LoanFeeCheckpoint waiver = this.checkpointRepository
                .saveAndFlush(LoanFeeCheckpoint.waived(loan, checkpoint, command.stringValueOfParameterNamed("note").trim()));
        return result(command, loan, waiver.getId());
    }

    @Transactional
    @Override
    public CommandProcessingResult undoWaiveFee(final Long loanId, final JsonCommand command) {
        final Loan loan = findActiveLoan(loanId);
        final List<LoanFeeCheckpoint> checkpoints = this.checkpointRepository.findByLoanIdOrderByInstallmentNumberAsc(loanId);
        final LoanFeeCheckpoint latest = checkpoints.isEmpty() ? null : checkpoints.get(checkpoints.size() - 1);
        if (latest == null || !latest.isWaived()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.fee.lock.no.waiver.to.undo",
                    "The latest fee checkpoint on this loan was not waived.", loanId);
        }
        if (this.feeLockDomainService.evaluate(loan).isRepaidPast(latest.getInstallmentNumber())) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.fee.lock.waiver.already.used",
                    "The waiver cannot be undone because later installments have already been repaid.", loanId);
        }
        this.checkpointRepository.delete(latest);
        return result(command, loan, latest.getId());
    }

    private Loan findActiveLoan(final Long loanId) {
        final Loan loan = this.loanAssembler.assembleFrom(loanId);
        if (!loan.status().isActive()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.fee.lock.loan.not.active",
                    "Fees can only be waived on an active loan.", loanId);
        }
        return loan;
    }

    private CommandProcessingResult result(final JsonCommand command, final Loan loan, final Long checkpointId) {
        return new CommandProcessingResultBuilder() //
                .withCommandId(command.commandId()) //
                .withEntityId(checkpointId) //
                .withOfficeId(loan.getOfficeId()) //
                .withClientId(loan.getClientId()) //
                .withGroupId(loan.getGroupId()) //
                .withLoanId(loan.getId()) //
                .build();
    }
}
