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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.accounting.unrealizedgainloss.data.UnrealizedGainLossData;
import org.apache.fineract.accounting.unrealizedgainloss.data.UnrealizedGainLossDetailData;
import org.apache.fineract.accounting.unrealizedgainloss.exception.UnrealizedGainLossNotFoundException;
import org.apache.fineract.infrastructure.core.domain.JdbcSupport;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UnrealizedGainLossReadPlatformServiceImpl implements UnrealizedGainLossReadPlatformService {

    private final JdbcTemplate jdbcTemplate;

    private static final class UnrealizedGainLossMapper implements RowMapper<UnrealizedGainLossData> {

        public String schema() {
            return " ugl.id as id, ugl.office_id as officeId, o.name as officeName, ugl.gl_closure_id as glClosureId,"
                    + " c.closing_date as closingDate, ugl.revaluation_date as revaluationDate, ugl.currency_code as currencyCode,"
                    + " ugl.previous_rate as previousRate, ugl.current_rate as currentRate, ugl.amount as amount,"
                    + " ugl.transaction_id as transactionId" + " from acc_unrealized_gain_loss ugl"
                    + " inner join m_office o on o.id = ugl.office_id" + " inner join acc_gl_closure c on c.id = ugl.gl_closure_id";
        }

        @Override
        public UnrealizedGainLossData mapRow(final ResultSet rs, @SuppressWarnings("unused") final int rowNum) throws SQLException {
            return new UnrealizedGainLossData(rs.getLong("id"), rs.getLong("officeId"), rs.getString("officeName"),
                    rs.getLong("glClosureId"), JdbcSupport.getLocalDate(rs, "closingDate"), JdbcSupport.getLocalDate(rs, "revaluationDate"),
                    rs.getString("currencyCode"), rs.getBigDecimal("previousRate"), rs.getBigDecimal("currentRate"),
                    rs.getBigDecimal("amount"), rs.getString("transactionId"), null);
        }
    }

    private static final class UnrealizedGainLossDetailMapper implements RowMapper<UnrealizedGainLossDetailData> {

        public String schema() {
            return " d.gl_account_id as glAccountId, a.gl_code as glCode, a.name as glAccountName, d.balance as balance,"
                    + " d.amount as amount" + " from acc_unrealized_gain_loss_detail d"
                    + " inner join acc_gl_account a on a.id = d.gl_account_id";
        }

        @Override
        public UnrealizedGainLossDetailData mapRow(final ResultSet rs, @SuppressWarnings("unused") final int rowNum) throws SQLException {
            return new UnrealizedGainLossDetailData(rs.getLong("glAccountId"), rs.getString("glCode"), rs.getString("glAccountName"),
                    rs.getBigDecimal("balance"), rs.getBigDecimal("amount"));
        }
    }

    @Override
    public List<UnrealizedGainLossData> retrieveAll(final Long officeId, final Long glClosureId, final LocalDate fromDate,
            final LocalDate toDate) {
        final UnrealizedGainLossMapper rm = new UnrealizedGainLossMapper();
        final StringBuilder sql = new StringBuilder("select ").append(rm.schema());

        final List<Object> params = new ArrayList<>();
        boolean whereAdded = false;

        if (officeId != null) {
            sql.append(" where ugl.office_id = ?");
            params.add(officeId);
            whereAdded = true;
        }

        if (glClosureId != null) {
            sql.append(whereAdded ? " and" : " where").append(" ugl.gl_closure_id = ?");
            params.add(glClosureId);
            whereAdded = true;
        }

        if (fromDate != null) {
            sql.append(whereAdded ? " and" : " where").append(" ugl.revaluation_date >= ?");
            params.add(fromDate);
            whereAdded = true;
        }

        if (toDate != null) {
            sql.append(whereAdded ? " and" : " where").append(" ugl.revaluation_date <= ?");
            params.add(toDate);
        }

        sql.append(" ORDER BY ugl.revaluation_date DESC, o.name ASC");

        return this.jdbcTemplate.query(sql.toString(), rm, params.toArray()); // NOSONAR
    }

    @Override
    public UnrealizedGainLossData retrieveById(final Long unrealizedGainLossId) {
        final UnrealizedGainLossData data;
        try {
            final UnrealizedGainLossMapper rm = new UnrealizedGainLossMapper();
            final String sql = "select " + rm.schema() + " where ugl.id = ?";
            data = this.jdbcTemplate.queryForObject(sql, rm, new Object[] { unrealizedGainLossId });
        } catch (final EmptyResultDataAccessException e) {
            throw new UnrealizedGainLossNotFoundException(unrealizedGainLossId, e);
        }

        final UnrealizedGainLossDetailMapper detailMapper = new UnrealizedGainLossDetailMapper();
        final String detailSql = "select " + detailMapper.schema() + " where d.unrealized_gain_loss_id = ? ORDER BY a.gl_code";
        return data.withDetails(this.jdbcTemplate.query(detailSql, detailMapper, unrealizedGainLossId));
    }
}
