package com.trading.coin.batch.classifier;

import java.util.Map;

import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.classify.Classifier;
import org.springframework.classify.SubclassClassifier;

import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.model.outbound.MutualFundOutbound;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;

/** Classifies each outbound element, never the enclosing row's list. */
public class CoinRecordOutboundClassifier implements Classifier<BaseOutbound, ItemWriter<? super BaseOutbound>> {
    private static final long serialVersionUID = 3741933122115849637L;
    private final SubclassClassifier<BaseOutbound, ItemWriter<? super BaseOutbound>> classifier;

    public CoinRecordOutboundClassifier(ItemWriter<MutualFundOutbound> funds,
            ItemWriter<MutualFundTxnOutbound> transactions) {
        classifier = new SubclassClassifier<>(Map.of(
                MutualFundOutbound.class, typedWriter(MutualFundOutbound.class, funds),
                MutualFundTxnOutbound.class, typedWriter(MutualFundTxnOutbound.class, transactions)), null);
    }

    @Override
    public ItemWriter<? super BaseOutbound> classify(BaseOutbound item) {
        ItemWriter<? super BaseOutbound> writer = classifier.classify(item);
        if (writer == null) throw new IllegalArgumentException("Unsupported Coin output type");
        return writer;
    }

    // Preserve typed writer contracts without unchecked generic casts.
    private static <T extends BaseOutbound> ItemWriter<BaseOutbound> typedWriter(Class<T> type, ItemWriter<T> writer) {
        return items -> {
            Chunk<T> typed = new Chunk<T>();
            for (BaseOutbound item : items) typed.add(type.cast(item));
            writer.write(typed);
        };
    }
}
