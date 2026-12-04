package com.trading.coin.batch.writer;

import java.util.List;

import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.support.ClassifierCompositeItemWriter;

import com.trading.coin.batch.model.outbound.BaseOutbound;

/** Flattens row outputs so Spring Batch classifies every individual element. */
public class CoinRecordWriter implements ItemWriter<List<BaseOutbound>> {
    private final ClassifierCompositeItemWriter<BaseOutbound> delegate;

    public CoinRecordWriter(ClassifierCompositeItemWriter<BaseOutbound> delegate) {
        this.delegate = delegate;
    }

    @Override
    public void write(Chunk<? extends List<BaseOutbound>> chunk) throws Exception {
        Chunk<BaseOutbound> outboundItems = new Chunk<BaseOutbound>();
        for (List<BaseOutbound> outputs : chunk) {
            for (BaseOutbound output : outputs) outboundItems.add(output);
        }
        delegate.write(outboundItems);
    }
}
