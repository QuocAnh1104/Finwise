package com.finwise.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.ErrorCode;
import com.finwise.common.GlobalExceptionHandler;
import com.finwise.security.JwtAuthFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import static com.finwise.config.CoreConfig.API_PREFIX;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthFilter jwtFilter, ObjectMapper mapper) throws Exception {
        http.csrf(c -> c.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .authorizeHttpRequests(a -> a
                        // Dispatch bất đồng bộ (SSE) và trang lỗi đã được xác thực ở request gốc
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC, jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(API_PREFIX + "/health").permitAll()
                        .requestMatchers(API_PREFIX + "/auth/**").permitAll()
                        .requestMatchers(API_PREFIX + "/plaid/webhook").permitAll()
                        .requestMatchers("/files/avatars/**", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**", "/error").permitAll()
                        .requestMatchers(API_PREFIX + "/admin/**").hasRole("ADMIN")
                        .requestMatchers(API_PREFIX + "/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> {
                            Object code = req.getAttribute(JwtAuthFilter.AUTH_ERROR);
                            GlobalExceptionHandler.write(res, mapper,
                                    code instanceof ErrorCode c ? c : ErrorCode.UNAUTHENTICATED, null);
                        })
                        .accessDeniedHandler((req, res, ex) ->
                                GlobalExceptionHandler.write(res, mapper, ErrorCode.FORBIDDEN, null)))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** Filter JWT chỉ chạy trong chuỗi bảo mật, không đăng ký thêm lần nữa ở servlet container. */
    @Bean
    public FilterRegistrationBean<JwtAuthFilter> jwtFilterRegistration(JwtAuthFilter filter) {
        FilterRegistrationBean<JwtAuthFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }
}
