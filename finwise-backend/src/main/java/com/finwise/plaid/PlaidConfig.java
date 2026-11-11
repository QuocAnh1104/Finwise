package com.finwise.plaid;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;

@Slf4j
@Configuration
public class PlaidConfig {

    @Bean
    public PlaidClient plaidClient(AppProperties props, RestClient.Builder builder, ObjectMapper mapper, Clock clock) {
        AppProperties.Plaid p = props.getPlaid();
        if (p.mock()) {
            log.info("Plaid: chế độ GIẢ LẬP (dữ liệu ngân hàng mẫu bằng VND). Đặt PLAID_ENV + PLAID_CLIENT_ID + PLAID_SECRET để dùng Plaid thật.");
            return new MockPlaidClient(clock);
        }
        log.info("Plaid: môi trường {} ({})", p.getEnv(), p.baseUrl());
        return new RealPlaidClient(p, builder, mapper, clock);
    }
}
