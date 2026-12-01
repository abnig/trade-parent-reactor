package com.trading.coin.batch.reader.mapper;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.function.Function;

import org.springframework.batch.infrastructure.item.file.mapping.FieldSetMapper;
import org.springframework.batch.infrastructure.item.file.transform.FieldSet;
import org.springframework.validation.BindException;

import com.trading.coin.batch.model.inbound.CoinRecord;

public class CoinRecordFieldSetMapper implements FieldSetMapper<CoinRecord> {
	private static final DateTimeFormatter TRADE_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ENGLISH)
			.withResolverStyle(ResolverStyle.STRICT);
	private static final DateTimeFormatter ORDERED_AT = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH)
			.withResolverStyle(ResolverStyle.STRICT);

	@Override
	public CoinRecord mapFieldSet(FieldSet fieldSet) throws BindException {
		CoinRecord entity = new CoinRecord();
		BindException errors = new BindException(entity, "coinRecord");

		entity.setClientId(fieldSet.readRawString("clientId"));
		entity.setIsin(fieldSet.readRawString("isin"));
		entity.setSchemeName(fieldSet.readRawString("schemeName"));
		entity.setPlan(fieldSet.readRawString("plan"));
		entity.setTransactionMode(fieldSet.readRawString("transactionMode"));
		entity.setSettlementId(fieldSet.readRawString("settlementId"));
		entity.setTradeDate(parseRequired(fieldSet, "tradeDate", value -> LocalDate.parse(value, TRADE_DATE), errors));
		entity.setOrderedAt(parseRequired(fieldSet, "orderedAt", value -> LocalTime.parse(value, ORDERED_AT), errors));
		entity.setFolioNumber(fieldSet.readRawString("folioNumber"));
		entity.setAmount(parse(fieldSet, "amount", BigDecimal::new, errors));
		entity.setUnits(parse(fieldSet, "units", BigDecimal::new, errors));
		entity.setNav(parse(fieldSet, "nav", BigDecimal::new, errors));
		entity.setStatus(fieldSet.readRawString("status"));
		entity.setExchangeOrderId(fieldSet.readRawString("exchangeOrderId"));
		entity.setRemarks(fieldSet.readRawString("remarks"));
		entity.setTag(fieldSet.readRawString("tag"));

		if (errors.hasErrors()) {
			throw errors;
		}
		return entity;
	}

	private static <T> T parseRequired(FieldSet fields, String name, Function<String, T> parser, BindException errors) {
		String value = fields.readRawString(name);
		if (value == null || value.isBlank()) {
			errors.rejectValue(name, "required", name + " is required");
			return null;
		}
		return parse(fields, name, parser, errors);
	}

	/** Blank optional typed values remain unknown; business validation belongs to the processor. */
	private static <T> T parse(FieldSet fields, String name, Function<String, T> parser, BindException errors) {
		String value = fields.readRawString(name);
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return parser.apply(value.strip());
		} catch (IllegalArgumentException | DateTimeException exception) {
			// Do not include the source value or parser cause in Batch diagnostics.
			errors.rejectValue(name, "typeMismatch", "Invalid " + name + " value");
			return null;
		}
	}

}
