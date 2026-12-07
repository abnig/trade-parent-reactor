package com.trading.kite;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

import com.trading.kite.cli.BatchCliConfiguration;

/** Standalone host only. Reusable job definitions live in trade-batch-core. */
@SpringBootConfiguration
@EnableAutoConfiguration
@AutoConfigurationPackage(basePackages = "com.trading")
@Import(BatchCliConfiguration.class)
public class TradeBatchApplication {
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(TradeBatchApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        // The runner waits for every submitted job; closing releases executors and the pool.
        try (ConfigurableApplicationContext context = application.run(args)) {
            SpringApplication.exit(context);
        }
    }
}
