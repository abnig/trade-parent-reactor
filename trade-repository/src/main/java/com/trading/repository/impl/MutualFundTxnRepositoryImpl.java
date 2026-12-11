package com.trading.repository.impl;

import java.sql.ResultSet;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.trading.model.MutualFundTxn;
import com.trading.model.enums.TransactionType;
import com.trading.model.result.TransactionSummary;
import com.trading.model.result.FundInvestmentSummary;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.PageRequest;

@Repository
public class MutualFundTxnRepositoryImpl implements MutualFundTxnRepository {

	private final JdbcTemplate jdbcTemplate;

	public MutualFundTxnRepositoryImpl(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

    @Override
    public List<FundInvestmentSummary> getFundInvestments() {
        String sql = """
                SELECT f.mutual_fund_id, f.mutual_fund_name,
                       COALESCE(SUM(CASE WHEN t.txn_type = 'BUY' THEN t.amount
                                         WHEN t.txn_type = 'SELL' THEN -t.amount ELSE 0 END), 0) AS total_invested
                FROM mutual_fund f
                LEFT JOIN mutual_fund_txn t ON t.mutual_fund_id = f.mutual_fund_id AND t.status IS DISTINCT FROM 'CANCELLED_BY_USER'
                GROUP BY f.mutual_fund_id, f.mutual_fund_name
                ORDER BY f.mutual_fund_name, f.mutual_fund_id
                """;
        return jdbcTemplate.query(sql,
                (rs, row) -> new FundInvestmentSummary(rs.getLong("mutual_fund_id"),
                        rs.getString("mutual_fund_name"), rs.getBigDecimal("total_invested")));
    }

	// CREATE
	@Override
	public MutualFundTxn save(MutualFundTxn txn) {
        TxnWriteGuard.validateStatus(txn);
        if (txn.getSourceUploadId() != null) {
            Long valid = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM coin_upload_file_dtls u JOIN mutual_fund_broker_account b ON b.owner_user_id=u.owner_user_id JOIN mutual_fund f ON f.broker_account_id=b.broker_account_id WHERE u.upload_id=? AND f.mutual_fund_id=? AND u.status='RUNNING'",
                    Long.class, txn.getSourceUploadId(), txn.getMutualFundId());
            if (valid != 1) throw new com.trading.repository.CoinUploadStateException("Invalid transaction file provenance.");
        }

        String sql = """
                INSERT INTO mutual_fund_txn
                    (mutual_fund_id,
                     amount,
                     txn_date, units, avg_price, txn_type, status, exchange_order_id, remarks, tag, settlement_id, sensex_candle_id, nifty50_candle_id, source_upload_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING mutual_fund_txn_id
                """;

        Long generatedId = jdbcTemplate.queryForObject(
                sql,
                Long.class,
                txn.getMutualFundId(),
                txn.getAmount(),
                txn.getTxnDate(),
                txn.getUnits(),
                txn.getAvgPrice(),
                txn.getTransactionType().name(),
                txn.getStatus(), txn.getExchangeOrderId(), txn.getRemarks(), txn.getTag(), txn.getSettlementId(), txn.getSensexCandleId(), txn.getNifty50CandleId(), txn.getSourceUploadId()
        );

        txn.setMutualFundTxnId(generatedId);

        return findById(generatedId);
    }

	// READ - Find all
	@Override
	public List<MutualFundTxn> findAll(PageRequest pageRequest) {

		String sql = """
				SELECT mutual_fund_txn_id,
				       mutual_fund_id,
				       amount, units, avg_price,
				       create_date,
				       update_date,
				       txn_date,
				       txn_type, status, exchange_order_id, remarks, tag, settlement_id, sensex_candle_id, nifty50_candle_id, source_upload_id
				FROM mutual_fund_txn
                WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER'
				ORDER BY mutual_fund_txn_id
				LIMIT ? OFFSET ?
				""";

		return jdbcTemplate.query(sql, this::mapRow, pageRequest.size(), pageRequest.offset());
	}

	@Override
	public long count() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER'", Long.class);
	}

	// READ - Find by ID
	@Override
	public MutualFundTxn findById(Long id) {

		String sql = """
				SELECT mutual_fund_txn_id,
				       mutual_fund_id,
				       amount, units, avg_price,
				       create_date,
				       update_date,
				       txn_date,
				       txn_type, status, exchange_order_id, remarks, tag, settlement_id, sensex_candle_id, nifty50_candle_id, source_upload_id
				FROM mutual_fund_txn
				WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER' AND mutual_fund_txn_id = ?
				""";

		return jdbcTemplate.queryForObject(sql, this::mapRow, id);
	}

	// READ - Find transactions for a mutual fund
	@Override
	public List<MutualFundTxn> findByMutualFundId(Long mutualFundId, PageRequest pageRequest) {

		String sql = """
				SELECT mutual_fund_txn_id,
				       mutual_fund_id,
				       amount, units, avg_price,
				       create_date,
				       update_date,
				       txn_date,
				       txn_type, status, exchange_order_id, remarks, tag, settlement_id, sensex_candle_id, nifty50_candle_id, source_upload_id
				FROM mutual_fund_txn
				WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER' AND mutual_fund_id = ?
				ORDER BY txn_date DESC, mutual_fund_txn_id
				LIMIT ? OFFSET ?
				""";

		return jdbcTemplate.query(sql, this::mapRow, mutualFundId, pageRequest.size(), pageRequest.offset());
	}

	@Override
	public long countByMutualFundId(Long mutualFundId) {
		return jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM mutual_fund_txn WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER' AND mutual_fund_id = ?", Long.class, mutualFundId);
	}

	@Override
	public TransactionSummary getSummary() {
		String sql = """
				SELECT COALESCE(SUM(amount), 0) AS total_value,
				       COALESCE(SUM(units), 0) AS total_units
				FROM mutual_fund_txn WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER'
				""";
		return jdbcTemplate.queryForObject(sql, this::mapSummaryRow);
	}

	@Override
	public TransactionSummary getSummary(Long mutualFundId) {
		String sql = """
				SELECT COALESCE(SUM(amount), 0) AS total_value,
				       COALESCE(SUM(units), 0) AS total_units
				FROM mutual_fund_txn
				WHERE status IS DISTINCT FROM 'CANCELLED_BY_USER' AND mutual_fund_id = ?
				""";
		return jdbcTemplate.queryForObject(sql, this::mapSummaryRow, mutualFundId);
	}

	// UPDATE
	@Override
	public MutualFundTxn update(MutualFundTxn txn) {
        TxnWriteGuard.validateManual(txn);
        requireEditable(txn.getMutualFundTxnId());

		String sql = """
				       UPDATE mutual_fund_txn
				       SET mutual_fund_id = ?,
				           amount = ?,
				           txn_date = ?,
				           units = ?,
						   avg_price = ?,
						   txn_type = ?,
                           status = COALESCE(?, status),
                           exchange_order_id = COALESCE(?, exchange_order_id),
                           remarks = COALESCE(?, remarks),
                           tag = COALESCE(?, tag),
                           settlement_id = COALESCE(?, settlement_id),
				           update_date = CURRENT_TIMESTAMP
				       WHERE mutual_fund_txn_id = ? AND source_upload_id IS NULL
				       """;

		jdbcTemplate.update(sql, txn.getMutualFundId(), txn.getAmount(), txn.getTxnDate(), txn.getUnits(),
				txn.getAvgPrice(), txn.getTransactionType().name(), txn.getStatus(), txn.getExchangeOrderId(), txn.getRemarks(), txn.getTag(), txn.getSettlementId(), txn.getMutualFundTxnId());

		return findById(txn.getMutualFundTxnId());
	}

	// DELETE
	@Override
	public boolean deleteById(Long id) {
        requireEditable(id);

		String sql = """
				DELETE FROM mutual_fund_txn
				WHERE mutual_fund_txn_id = ? AND source_upload_id IS NULL
				""";

		return jdbcTemplate.update(sql, id) > 0;
	}

    private void requireEditable(Long id) {
        List<Long> origins = jdbcTemplate.query("SELECT source_upload_id FROM mutual_fund_txn WHERE mutual_fund_txn_id=?",
                (rs, row) -> rs.getObject(1, Long.class), id);
        if (origins.stream().anyMatch(java.util.Objects::nonNull)) throw TxnWriteGuard.imported();
    }
    @Override public List<MutualFundTxn> findActiveByAccountAndOrderId(Long accountId, String orderId) {
        return jdbcTemplate.query("SELECT * FROM mutual_fund_txn WHERE exchange_order_id=? AND status IS DISTINCT FROM 'CANCELLED_BY_USER'"
                + " AND mutual_fund_id IN (SELECT mutual_fund_id FROM mutual_fund WHERE broker_account_id=?)", this::mapRow, orderId, accountId);
    }
    @Override public List<MutualFundTxn> findByUploadId(long uploadId, PageRequest page) {
        return jdbcTemplate.query("SELECT * FROM mutual_fund_txn WHERE source_upload_id=? ORDER BY mutual_fund_txn_id LIMIT ? OFFSET ?",
                this::mapRow, uploadId, page.size(), page.offset());
    }
    @Override public long countByUploadId(long uploadId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE source_upload_id=?", Long.class, uploadId);
    }

	private MutualFundTxn mapRow(ResultSet rs, int rowNum) throws java.sql.SQLException {

		MutualFundTxn txn = new MutualFundTxn();
        txn.setSensexCandleId(rs.getObject("sensex_candle_id", Long.class));
        txn.setNifty50CandleId(rs.getObject("nifty50_candle_id", Long.class));
        txn.setSourceUploadId(rs.getObject("source_upload_id", Long.class));
        txn.setStatus(rs.getString("status"));
        txn.setExchangeOrderId(rs.getString("exchange_order_id"));
        txn.setRemarks(rs.getString("remarks"));
        txn.setTag(rs.getString("tag"));
        txn.setSettlementId(rs.getString("settlement_id"));


		txn.setMutualFundTxnId(rs.getLong("mutual_fund_txn_id"));

		txn.setMutualFundId(rs.getLong("mutual_fund_id"));

		txn.setAmount(rs.getBigDecimal("amount"));
		
		txn.setTransactionType(TransactionType.valueOf(rs.getString("txn_type")));

		// New columns

		txn.setUnits(rs.getBigDecimal("units"));

		txn.setAvgPrice(rs.getBigDecimal("avg_price"));

		if (rs.getTimestamp("create_date") != null) {
			txn.setCreateDate(rs.getTimestamp("create_date").toLocalDateTime());
		}

		if (rs.getTimestamp("update_date") != null) {
			txn.setUpdateDate(rs.getTimestamp("update_date").toLocalDateTime());
		}

		if (rs.getTimestamp("txn_date") != null) {
			txn.setTxnDate(rs.getTimestamp("txn_date").toLocalDateTime());
		}

		return txn;
	}

	private TransactionSummary mapSummaryRow(ResultSet rs, int rowNum) throws java.sql.SQLException {
		return new TransactionSummary(rs.getBigDecimal("total_value"), rs.getBigDecimal("total_units"));
	}
}
