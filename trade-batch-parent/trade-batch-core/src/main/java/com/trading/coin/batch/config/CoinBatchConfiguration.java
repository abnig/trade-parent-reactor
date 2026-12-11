package com.trading.coin.batch.config;

import javax.sql.DataSource;
import com.trading.coin.batch.CoinImportSession;
import com.trading.repository.market.MutualFundCandleService;

import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.annotation.EnableJdbcJobRepository;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.batch.infrastructure.item.file.mapping.DefaultLineMapper;
import org.springframework.batch.infrastructure.item.file.transform.DelimitedLineTokenizer;
import org.springframework.batch.infrastructure.item.support.ClassifierCompositeItemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.jdbc.support.JdbcTransactionManager;

import com.trading.coin.batch.classifier.CoinRecordOutboundClassifier;
import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.listener.CoinCompletionListener;
import com.trading.coin.batch.processor.CoinRecordProcessor;
import com.trading.coin.batch.reader.CoinRecordFileItemReader;
import com.trading.coin.batch.reader.mapper.CoinRecordFieldSetMapper;
import com.trading.coin.batch.writer.CoinRecordWriter;
import com.trading.coin.batch.writer.CoinRecordMutualFundWriter;
import com.trading.coin.batch.writer.CoinRecordMutualFundTxnWriter;
import com.trading.coin.batch.tasklet.CoinFileImportTasklet;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;
import com.trading.repository.MutualFundTxnRepository;

// Import explicitly into the isolated Coin context, never scan into the REST root context.
@EnableBatchProcessing(transactionManagerRef = "coinTransactionManager", taskExecutorRef = "coinTaskExecutor")
@EnableJdbcJobRepository(dataSourceRef = "dataSource", transactionManagerRef = "coinTransactionManager")
@Configuration
public class CoinBatchConfiguration {
	public static final String JOB_NAME = "coin-transaction-upload-job";

	@Bean
	public JdbcTransactionManager coinTransactionManager(DataSource source) {
		return new JdbcTransactionManager(source);
	}

	@Bean
	public SyncTaskExecutor coinTaskExecutor() {
		return new SyncTaskExecutor();
	}
	
	
	@Bean
	@StepScope
	public CoinRecordFileItemReader coinRecordFileItemReader() {

		DelimitedLineTokenizer lineTokenizer = new DelimitedLineTokenizer();
		lineTokenizer.setDelimiter(",");
		lineTokenizer.setNames("clientId", "isin", "schemeName", "plan", "transactionMode", "settlementId", "tradeDate",
				"orderedAt", "folioNumber", "amount", "units", "nav", "status", "exchangeOrderId", "remarks",
				"tag");

		DefaultLineMapper<CoinRecord> lineMapper = new DefaultLineMapper<CoinRecord>();
		lineMapper.setLineTokenizer(lineTokenizer);
		lineMapper.setFieldSetMapper(new CoinRecordFieldSetMapper());

		CoinRecordFileItemReader coinRecordFileItemReader = new CoinRecordFileItemReader(lineMapper);
		coinRecordFileItemReader.setLinesToSkip(1);
		// Failed files are atomic: a re-upload always reads its newly staged bytes from record one.
		coinRecordFileItemReader.setSaveState(false);

		return coinRecordFileItemReader;
	}

    @Bean
    @StepScope
    public CoinRecordProcessor coinRecordProcessor(MutualFundBrokerAccountRepository brokers,
            MutualFundRepository funds, MutualFundTxnRepository transactions, CoinImportSession session) {
        return new CoinRecordProcessor(brokers, funds, transactions, session);
    }

    @Bean
    public ClassifierCompositeItemWriter<BaseOutbound> coinOutboundWriter(MutualFundTxnRepository transactions, MutualFundCandleService candles) {
        ClassifierCompositeItemWriter<BaseOutbound> writer = new ClassifierCompositeItemWriter<>();
        writer.setClassifier(new CoinRecordOutboundClassifier(
                new CoinRecordMutualFundWriter(), new CoinRecordMutualFundTxnWriter(transactions, candles)));
        return writer;
    }

    @Bean
    public CoinRecordWriter coinRecordWriter(ClassifierCompositeItemWriter<BaseOutbound> coinOutboundWriter) {
        return new CoinRecordWriter(coinOutboundWriter);
    }

    @Bean
    public Step coinTransactionUploadStep(JobRepository jobRepository,
            @Qualifier("coinTransactionManager") JdbcTransactionManager transactionManager,
            CoinRecordFileItemReader reader, CoinRecordProcessor processor, CoinRecordWriter writer, CoinImportSession session) {
        return new StepBuilder("coin-transaction-upload-step", jobRepository)
                .tasklet(new CoinFileImportTasklet(reader, processor, writer, session), transactionManager)
                .stream(reader).listener(reader).listener(processor).build();
    }

    @Bean(name = JOB_NAME)
    public Job coinTransactionUploadJob(JobRepository jobRepository, Step coinTransactionUploadStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                // Failed instances can restart with a newly staged, non-identifying inputFile path.
                .listener(new CoinCompletionListener()).start(coinTransactionUploadStep).build();
    }

}
