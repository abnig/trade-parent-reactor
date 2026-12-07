package com.trading.mcp.conf;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.trading.mcp.tools.TradeMcpServerTools;

@Configuration
public class McpConfig {

	@Bean
	public ToolCallbackProvider tradeToolCallbackProvider(TradeMcpServerTools tradeMcpServerTools) {
		return MethodToolCallbackProvider.builder().toolObjects(tradeMcpServerTools).build();
	}

}
