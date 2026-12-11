package com.trading.upload;

import javax.sql.DataSource;
import com.trading.repository.market.MutualFundCandleService;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.repository.UserPortfolioRepositoryFactory;

@Configuration(proxyBeanMethods = false)
public class CoinUploadConfiguration {
    @Bean
    com.trading.repository.CoinUploadRepository coinUploadRepository(DataSource dataSource) {
        return new com.trading.repository.impl.JdbcCoinUploadRepository(dataSource);
    }

    @Bean
    CoinTransactionUploadJobService coinTransactionUploadJobService(
            DataSource dataSource, UserPortfolioRepositoryFactory repositories, MutualFundCandleService candles, com.trading.repository.CoinUploadRepository uploads) {
        return new CoinTransactionUploadJobService(dataSource, repositories, candles, uploads);
    }
}
