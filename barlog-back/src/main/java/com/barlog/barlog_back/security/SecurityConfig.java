package com.barlog.barlog_back.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    private final String corsOrigin;
    private final ObjectMapper mapper;

    public SecurityConfig(JwtAuthenticationFilter jwtFilter,
                          @Value("${barlog.cors.allowed-origin:http://localhost:5173}") String corsOrigin,
                          ObjectMapper mapper) {
        this.jwtFilter = jwtFilter;
        this.corsOrigin = corsOrigin;
        this.mapper = mapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .cors(c -> c.configurationSource(corsSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> jsonError(res, 401,
                    "Authentication required. Please log in."))
                .accessDeniedHandler((req, res, ex) -> jsonError(res, 403,
                    "Access denied. ROLE_PRACTITIONER required."))
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/google", "/api/auth/login", "/api/auth/forgot-password", "/api/auth/reset-password").permitAll()
                .requestMatchers("/error").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/health").permitAll()   // uptime pinger
                .requestMatchers(HttpMethod.GET, "/api/storage/object").permitAll()   // local presigned URL (signed, expiring)
                .requestMatchers(HttpMethod.PUT, "/api/storage/object").permitAll()
                .requestMatchers("/api/dashboard/practitioner").hasRole("PRACTITIONER")
                .requestMatchers("/api/exercises/**", "/api/sessions/**", "/api/sets/**", "/api/progress/**", "/api/journal/**", "/api/videos/**").hasRole("PRACTITIONER")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        for (String o : corsOrigin.split(",")) {
            String t = o.trim();
            if (t.contains("*")) {
                // Credentials (the JWT header) must never be shared with any origin: list the exact frontend URL(s)
                throw new IllegalStateException("CORS_ALLOWED_ORIGIN must list exact origins, not '" + t + "'.");
            }
            if (!t.isEmpty()) cfg.addAllowedOrigin(t);
        }
        if (cfg.getAllowedOrigins() == null || cfg.getAllowedOrigins().isEmpty()) {
            cfg.setAllowedOrigins(Collections.singletonList("http://localhost:5173"));
        }
        cfg.setAllowedMethods(Arrays.asList("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
        cfg.setAllowedHeaders(Arrays.asList("Authorization","Content-Type","X-Requested-With","Accept","Origin"));
        cfg.setExposedHeaders(Collections.singletonList("Authorization"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }

    private void jsonError(HttpServletResponse res, int status, String message) {
        try {
            res.setStatus(status);
            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", status);
            body.put("message", message);
            body.put("timestamp", Instant.now().toString());
            mapper.writeValue(res.getOutputStream(), body);
        } catch (Exception ignored) {}
    }
}
