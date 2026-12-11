package com.trading.coin.batch.tasklet;

import java.util.List;
import com.trading.coin.batch.CoinImportSession;

import org.springframework.batch.core.job.JobInterruptedException;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.model.outbound.BaseOutbound;

/**
 * One invocation, and therefore one TaskletStep transaction, consumes the whole file.
 * Batches bound the output buffer; they are not commit boundaries. Delegates must
 * use the step's datasource/transaction, without independent commits or async work.
 */
public class CoinFileImportTasklet implements Tasklet {
    private static final int WRITE_BATCH_SIZE = 100;
    private final CoinImportSession session;
    private final ItemReader<CoinRecord> reader;
    private final ItemProcessor<CoinRecord, List<BaseOutbound>> processor;
    private final ItemWriter<List<BaseOutbound>> writer;

    public CoinFileImportTasklet(ItemReader<CoinRecord> reader,
            ItemProcessor<CoinRecord, List<BaseOutbound>> processor, ItemWriter<List<BaseOutbound>> writer) {
        this(reader, processor, writer, null);
    }

    public CoinFileImportTasklet(ItemReader<CoinRecord> reader,
            ItemProcessor<CoinRecord, List<BaseOutbound>> processor, ItemWriter<List<BaseOutbound>> writer,
            CoinImportSession session) {
        this.session = session;
        this.reader = reader;
        this.processor = processor;
        this.writer = writer;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext context) throws Exception {
        if (session != null) session.begin(contribution.getStepExecution());
        Chunk<List<BaseOutbound>> outputs = new Chunk<List<BaseOutbound>>();
        while (true) {
            checkStopped(contribution);
            CoinRecord record = reader.read();
            if (record == null) break;
            contribution.incrementReadCount();
            List<BaseOutbound> outboundItems = processor.process(record);
            if (outboundItems == null) {
                contribution.incrementFilterCount();
            } else {
                outputs.add(outboundItems);
            }
            if (outputs.size() == WRITE_BATCH_SIZE) {
                write(outputs, contribution);
                outputs = new Chunk<>();
            }
        }
        if (!outputs.isEmpty()) write(outputs, contribution);
        checkStopped(contribution);
        if (session != null) session.complete();
        return RepeatStatus.FINISHED;
    }

    private void write(Chunk<List<BaseOutbound>> outputs, StepContribution contribution) throws Exception {
        checkStopped(contribution);
        writer.write(outputs);
        contribution.incrementWriteCount(outputs.size());
    }

    private void checkStopped(StepContribution contribution) throws JobInterruptedException {
        if (Thread.currentThread().isInterrupted() || contribution.getStepExecution().isTerminateOnly()) {
            throw new JobInterruptedException("Coin upload stopped before file commit");
        }
    }
}
