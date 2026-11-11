package com.finwise;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class FinwiseApplication {

    public static void main(String[] args) {
        // Máy chủ lưu UTC; ngày "không giờ" tính theo Asia/Ho_Chi_Minh (API_CONTRACT §1)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(FinwiseApplication.class, args);
    }
}
