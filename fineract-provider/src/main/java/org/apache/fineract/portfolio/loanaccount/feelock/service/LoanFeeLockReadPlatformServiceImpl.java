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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.domain.JdbcSupport;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.feelock.data.LoanFeeCheckpointData;
import org.apache.fineract.portfolio.loanaccount.feelock.data.LoanFeeLockData;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeLockRule;
import org.apache.fineract.portfolio.loanaccount.feelock.domain.LoanFeeLockStatus;
import org.apache.fineract.portfolio.loanaccount.service.LoanAssembler;
import org.apache.fineract.portfolio.loanaccount.service.LoanReadPlatformService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LoanFeeLockReadPlatformServiceImpl implements LoanFeeLockReadPlatformService {

    private final JdbcTemplate jdbcTemplate;
    private final LoanReadPlatformService loanReadPlatformService;
    private final LoanAssembler loanAssembler;
    private final LoanFeeLockDomainService feeLockDomainService;

    @Transactional(readOnly = true)
    @Override
    public LoanFeeLockData retrieveFeeLock(final Long loanId) {
        // rejects loans outside the user's office hierarchy
        this.loanReadPlatformService.retrieveOne(loanId);

        final LoanFeeCheckpointMapper rm = new LoanFeeCheckpointMapper();
        final String sql = "select " + rm.schema() + " where fc.loan_id = ? order by fc.installment_number";
        final List<LoanFeeCheckpointData> checkpoints = this.jdbcTemplate.query(sql, rm, loanId); // NOSONAR

        final Loan loan = this.loanAssembler.assembleFrom(loanId);
        if (!loan.status().isActive()) {
            return new LoanFeeLockData(false, null, null, false, checkpoints);
        }
        final LoanFeeLockRule rule = this.feeLockDomainService.evaluate(loan);
        final LoanFeeCheckpointData latest = checkpoints.isEmpty() ? null : checkpoints.get(checkpoints.size() - 1);
        final boolean waiverUndoable = latest != null && LoanFeeLockStatus.WAIVED.name().equals(latest.getStatus())
                && !rule.isRepaidPast(latest.getInstallmentNumber());
        return new LoanFeeLockData(rule.isLocked(), rule.getOpenCheckpoint(),
                rule.getOpenCheckpoint() == null ? null : rule.getMaximumRepayment().getAmount(), waiverUndoable, checkpoints);
    }

    private static final class LoanFeeCheckpointMapper implements RowMapper<LoanFeeCheckpointData> {

        public String schema() {
            return " fc.id as id, fc.installment_number as installmentNumber, fc.status_enum as statusEnum, lc.amount as amount,"
                    + " fc.reason as reason, u.username as clearedBy, fc.created_on_utc as clearedOn" //
                    + " from m_loan_fee_checkpoint fc" //
                    + " join m_appuser u on u.id = fc.created_by" //
                    + " left join m_loan_charge lc on lc.id = fc.loan_charge_id";
        }

        @Override
        public LoanFeeCheckpointData mapRow(final ResultSet rs, @SuppressWarnings("unused") final int rowNum) throws SQLException {
            return new LoanFeeCheckpointData(rs.getLong("id"), JdbcSupport.getInteger(rs, "installmentNumber"),
                    LoanFeeLockStatus.fromInt(JdbcSupport.getInteger(rs, "statusEnum")).name(), rs.getBigDecimal("amount"),
                    rs.getString("reason"), rs.getString("clearedBy"), JdbcSupport.getLocalDate(rs, "clearedOn"));
        }
    }
}
