package com.fyf.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    public BCryptPasswordEncoder bCryptPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth->auth
                        .requestMatchers("/auth/**").permitAll()
                        // 登录态由网关统一校验（X-User-Id 透传），服务内不再拦截，
                        // 否则 /user/** 会先被 Spring Security 挡成 403
                        .requestMatchers("/user/**").permitAll()
                        // 健康检查探针：只暴露 health，且 show-details=never，不含内部信息
                        .requestMatchers("/actuator/health").permitAll()
                        // 接口文档（springdoc）：/v3/api-docs 提供 JSON，/swagger-ui/** 是页面
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().authenticated()
                );
        return http.build();
    }
}
