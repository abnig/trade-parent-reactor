package com.trading.repository.impl;

import java.sql.ResultSet;
import java.util.List;
import com.trading.model.MutualFundTxn;
import com.trading.model.enums.TransactionType;
import com.trading.model.result.TransactionSummary;
import com.trading.model.result.FundInvestmentSummary;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

/** Owner restriction is applied in SQL, including writes and aggregate counts. */
final class OwnedTxnRepository extends OwnedPortfolioJdbc implements MutualFundTxnRepository {
    OwnedTxnRepository(JdbcTemplate jdbc, long userId) { super(jdbc, userId); }

    private String scope() { return fundOwned("mutual_fund_id") + " AND status IS DISTINCT FROM 'CANCELLED_BY_USER'"; }

    @Override
    public List<FundInvestmentSummary> getFundInvestments() {
        String sql = """
                SELECT f.mutual_fund_id, f.mutual_fund_name,
                       COALESCE(SUM(CASE WHEN t.txn_type = 'BUY' THEN t.amount
                                         WHEN t.txn_type = 'SELL' THEN -t.amount ELSE 0 END), 0) AS total_invested
                FROM mutual_fund f
                LEFT JOIN mutual_fund_txn t ON t.mutual_fund_id = f.mutual_fund_id AND t.status IS DISTINCT FROM 'CANCELLED_BY_USER'
                WHERE f.broker_account_id IN (
                    SELECT broker_account_id FROM mutual_fund_broker_account WHERE owner_user_id = :owner)
                GROUP BY f.mutual_fund_id, f.mutual_fund_name
                ORDER BY f.mutual_fund_name, f.mutual_fund_id
                """;
        return jdbc.query(sql, parameters(),
                (rs, row) -> new FundInvestmentSummary(rs.getLong("mutual_fund_id"),
                        rs.getString("mutual_fund_name"), rs.getBigDecimal("total_invested")));
    }

    @Override
    public List<MutualFundTxn> findAll(PageRequest page) {
        return jdbc.query("SELECT * FROM mutual_fund_txn WHERE " + scope() + " ORDER BY mutual_fund_txn_id LIMIT :limit OFFSET :offset",
                parameters().addValue("limit", page.size()).addValue("offset", page.offset()), this::mapRow);
    }

    @Override
    public long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE " + scope(), parameters(), Long.class);
    }

    @Override
    public MutualFundTxn findById(Long id) {
        return jdbc.queryForObject("SELECT * FROM mutual_fund_txn WHERE mutual_fund_txn_id = :id AND " + scope(),
                parameters().addValue("id", id), this::mapRow);
    }

    @Override
    public MutualFundTxn save(MutualFundTxn item) {
        TxnWriteGuard.validateStatus(item);
        if (item.getSourceUploadId() != null) {
            Long valid = jdbc.queryForObject("SELECT COUNT(*) FROM coin_upload_file_dtls WHERE upload_id=:upload AND owner_user_id=:owner AND status='RUNNING'",
                    parameters().addValue("upload", item.getSourceUploadId()), Long.class);
            if (valid != 1) throw new com.trading.repository.CoinUploadStateException("Invalid transaction file provenance.");
        }
        long id = insert("INSERT INTO mutual_fund_txn (mutual_fund_id, amount, txn_date, units, avg_price, txn_type, status, exchange_order_id, remarks, tag, settlement_id, sensex_candle_id, nifty50_candle_id, source_upload_id) SELECT :mutual_fund_id, :amount, :txn_date, :units, :avg_price, :txn_type, :status, :exchange_order_id, :remarks, :tag, :settlement_id, :sensex_candle_id, :nifty50_candle_id, :source_upload_id WHERE " + fundOwned(":mutual_fund_id"),
                parameters().addValue("source_upload_id", item.getSourceUploadId()).addValue("sensex_candle_id", item.getSensexCandleId()).addValue("nifty50_candle_id", item.getNifty50CandleId()).addValue("mutual_fund_id", item.getMutualFundId()).addValue("amount", item.getAmount()).addValue("txn_date", item.getTxnDate()).addValue("units", item.getUnits()).addValue("avg_price", item.getAvgPrice()).addValue("txn_type", item.getTransactionType().name()).addValue("status", item.getStatus()).addValue("exchange_order_id", item.getExchangeOrderId()).addValue("remarks", item.getRemarks()).addValue("tag", item.getTag()).addValue("settlement_id", item.getSettlementId()), "mutual_fund_txn_id");
        item.setMutualFundTxnId(id);
        return findById(id);
    }

    @Override
    public MutualFundTxn update(MutualFundTxn item) {
        TxnWriteGuard.validateManual(item);
        requireEditable(item.getMutualFundTxnId());
        int rows = jdbc.update("UPDATE mutual_fund_txn SET sensex_candle_id = CASE WHEN CAST(txn_date AS DATE) = CAST(:txn_date AS DATE) THEN sensex_candle_id ELSE NULL END, nifty50_candle_id = CASE WHEN CAST(txn_date AS DATE) = CAST(:txn_date AS DATE) THEN nifty50_candle_id ELSE NULL END, mutual_fund_id = :mutual_fund_id, amount = :amount, txn_date = :txn_date, units = :units, avg_price = :avg_price, txn_type = :txn_type, status = COALESCE(:status, status), exchange_order_id = COALESCE(:exchange_order_id, exchange_order_id), remarks = COALESCE(:remarks, remarks), tag = COALESCE(:tag, tag), settlement_id = COALESCE(:settlement_id, settlement_id), update_date = CURRENT_TIMESTAMP WHERE mutual_fund_txn_id = :id AND source_upload_id IS NULL AND " + scope() + " AND " + fundOwned(":mutual_fund_id"),
                parameters().addValue("mutual_fund_id", item.getMutualFundId()).addValue("amount", item.getAmount()).addValue("txn_date", item.getTxnDate()).addValue("units", item.getUnits()).addValue("avg_price", item.getAvgPrice()).addValue("txn_type", item.getTransactionType().name()).addValue("status", item.getStatus()).addValue("exchange_order_id", item.getExchangeOrderId()).addValue("remarks", item.getRemarks()).addValue("tag", item.getTag()).addValue("settlement_id", item.getSettlementId()).addValue("id", item.getMutualFundTxnId()));
        requireUpdated(rows);
        return findById(item.getMutualFundTxnId());
    }

    @Override
    public boolean deleteById(Long id) {
        requireEditable(id);
        int rows = jdbc.update("DELETE FROM mutual_fund_txn WHERE mutual_fund_txn_id = :id AND source_upload_id IS NULL AND " + scope(), parameters().addValue("id", id));
        return rows > 0;
    }

    @Override
    public List<MutualFundTxn> findByMutualFundId(Long parentId, PageRequest page) {
        return jdbc.query("SELECT * FROM mutual_fund_txn WHERE mutual_fund_id = :parent AND " + scope()
                + " ORDER BY txn_date DESC, mutual_fund_txn_id LIMIT :limit OFFSET :offset",
                parameters().addValue("parent", parentId).addValue("limit", page.size()).addValue("offset", page.offset()), this::mapRow);
    }

    @Override
    public long countByMutualFundId(Long parentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE mutual_fund_id = :parent AND " + scope(),
                parameters().addValue("parent", parentId), Long.class);
    }

    @Override
    public TransactionSummary getSummary() {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) AS total_value, COALESCE(SUM(units), 0) AS total_units FROM mutual_fund_txn WHERE " + scope(), parameters(), this::mapSummaryRow);
    }

    @Override
    public TransactionSummary getSummary(Long mutualFundId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) AS total_value, COALESCE(SUM(units), 0) AS total_units FROM mutual_fund_txn WHERE mutual_fund_id = :parent AND " + scope(), parameters().addValue("parent", mutualFundId), this::mapSummaryRow);
    }

    private void requireEditable(Long id) {
        List<Long> origins = jdbc.query("SELECT source_upload_id FROM mutual_fund_txn WHERE mutual_fund_txn_id=:id AND " + fundOwned("mutual_fund_id"),
                parameters().addValue("id", id), (rs, row) -> rs.getObject(1, Long.class));
        if (origins.stream().anyMatch(java.util.Objects::nonNull)) throw TxnWriteGuard.imported();
    }

    @Override public List<MutualFundTxn> findActiveByAccountAndOrderId(Long accountId, String orderId) {
        return jdbc.query("SELECT * FROM mutual_fund_txn WHERE exchange_order_id=:orderId AND " + scope()
                + " AND mutual_fund_id IN (SELECT mutual_fund_id FROM mutual_fund WHERE broker_account_id=:account)",
                parameters().addValue("orderId", orderId).addValue("account", accountId), this::mapRow);
    }
    @Override public List<MutualFundTxn> findByUploadId(long uploadId, PageRequest page) {
        return jdbc.query("SELECT * FROM mutual_fund_txn WHERE source_upload_id=:upload AND " + fundOwned("mutual_fund_id")
                + " ORDER BY mutual_fund_txn_id LIMIT :limit OFFSET :offset",
                parameters().addValue("upload", uploadId).addValue("limit", page.size()).addValue("offset", page.offset()), this::mapRow);
    }
    @Override public long countByUploadId(long uploadId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE source_upload_id=:upload AND " + fundOwned("mutual_fund_id"),
                parameters().addValue("upload", uploadId), Long.class);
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
