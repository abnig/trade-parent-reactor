package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.support.ClassifierCompositeItemWriter;

import com.trading.coin.batch.classifier.CoinRecordOutboundClassifier;
import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.model.outbound.MutualFundBrokerAccountOutbound;
import com.trading.coin.batch.model.outbound.MutualFundOutbound;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.batch.writer.CoinRecordWriter;

class CoinRecordWriterTest {
    private final List<MutualFundOutbound> funds = new ArrayList<>();
    private final List<MutualFundTxnOutbound> transactions = new ArrayList<>();
    private final CoinRecordWriter writer = writer();

    @Test
    void classifiesEveryElementAcrossMixedRowOutputsAndGroupsByWriter() throws Exception {
        MutualFundOutbound fund = new MutualFundOutbound();
        MutualFundTxnOutbound first = new MutualFundTxnOutbound();
        MutualFundTxnOutbound second = new MutualFundTxnOutbound();
        MutualFundOutbound anotherFund = new MutualFundOutbound();
        writer.write(new Chunk<>(List.of(List.<BaseOutbound>of(fund, first),
                List.<BaseOutbound>of(second, anotherFund))));
        assertThat(funds).containsExactly(fund, anotherFund);
        assertThat(transactions).containsExactly(first, second);
    }

    @Test
    void springSubclassClassifierRoutesAnOutboundSubclass() throws Exception {
        class SpecializedTransaction extends MutualFundTxnOutbound { }
        SpecializedTransaction transaction = new SpecializedTransaction();
        writer.write(new Chunk<>(List.of(List.<BaseOutbound>of(transaction))));
        assertThat(transactions).containsExactly(transaction);
        assertThat(funds).isEmpty();
    }

    @Test
    void rejectsUnknownTypesBeforeCallingAnyDelegate() {
        assertThatThrownBy(() -> writer.write(new Chunk<>(List.of(List.<BaseOutbound>of(
                new MutualFundTxnOutbound(), new MutualFundBrokerAccountOutbound())))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Unsupported Coin output type");
        assertThat(transactions).isEmpty();
        assertThat(funds).isEmpty();
    }

    @Test
    void rejectsNullOutputInsteadOfDiscardingIt() {
        assertThatThrownBy(() -> writer.write(new Chunk<>(List.of(Arrays.<BaseOutbound>asList((BaseOutbound) null)))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Unsupported Coin output type");
    }

    @Test
    void acceptsEmptyOutputLists() throws Exception {
        writer.write(new Chunk<>(List.of(List.<BaseOutbound>of())));
        assertThat(transactions).isEmpty();
        assertThat(funds).isEmpty();
    }

    private CoinRecordWriter writer() {
        ClassifierCompositeItemWriter<BaseOutbound> composite = new ClassifierCompositeItemWriter<BaseOutbound>();
        composite.setClassifier(new CoinRecordOutboundClassifier(
                chunk -> funds.addAll(chunk.getItems()), chunk -> transactions.addAll(chunk.getItems())));
        return new CoinRecordWriter(composite);
    }
}
