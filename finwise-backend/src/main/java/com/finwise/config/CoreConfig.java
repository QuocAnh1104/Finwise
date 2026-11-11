package com.finwise.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.finwise.common.Times;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
@EnableAsync
public class CoreConfig implements WebMvcConfigurer {

    public static final String API_PREFIX = "/api/v1";

    private final AppProperties props;

    public CoreConfig(AppProperties props) {
        this.props = props;
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /** Luồng chạy nền (đồng bộ, index RAG, báo cáo, chat SSE) — virtual threads. */
    @Bean(destroyMethod = "shutdown")
    public ExecutorService backgroundExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Thời điểm trả về dạng ISO 8601 có offset +07:00 (API_CONTRACT §1). */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer instantAsVietnamTime() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(Instant.class, new JsonSerializer<>() {
            @Override
            public void serialize(Instant value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeString(Times.vn(value).withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            }
        });
        return builder -> builder.modulesToInstall(module);
    }

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(API_PREFIX, c -> c.isAnnotationPresent(RestController.class)
                && c.getPackageName().startsWith("com.finwise.web"));
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(props.corsOriginList().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("X-Request-Id", "Retry-After", "Content-Disposition")
                .allowCredentials(true);
    }

    /** Chỉ avatar được phục vụ công khai; tài liệu RAG và báo cáo không nằm trong thư mục này. */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String avatars = Path.of(props.getStorageDir(), "avatars").toAbsolutePath().toUri().toString();
        registry.addResourceHandler("/files/avatars/**").addResourceLocations(avatars);
    }
}
