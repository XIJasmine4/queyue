package com.specialweek.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.specialweek.common.web.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtDecoder accessJwtDecoder;
    private final ObjectMapper objectMapper;

    public SecurityConfig(
            @Qualifier("accessJwtDecoder") JwtDecoder accessJwtDecoder,
            ObjectMapper objectMapper
    ) {
        this.accessJwtDecoder = accessJwtDecoder;
        this.objectMapper = objectMapper;
    }

    /**
     * 配置接口访问权限和 JWT 认证。
     * @param http
     * @return
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Object roleClaim = jwt.getClaim("role");
            int role = roleClaim instanceof Number number ? number.intValue() : 0;
            String authority = switch (role) {
                case 9 -> "ROLE_ADMIN";
                case 1 -> "ROLE_MERCHANT";
                default -> "ROLE_USER";
            };
            return List.of(new SimpleGrantedAuthority(authority));
        });

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(
                                "/auth/register",
                                "/auth/login",
                                "/auth/token/refresh",
                                "/auth/logout",
                                "/auth/password/reset",
                                "/user/code",
                                "/upload/**"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/comments/*/*",
                                "/shop/**",
                                "/shop-type/**",
                                "/voucher/**",
                                "/product/feed",
                                "/product/*",
                                "/product/list/*",
                                "/works/hot", "/works/of/user", "/works/{id:[0-9]+}"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, "/merchant/shop-applications").authenticated()
                        .requestMatchers(HttpMethod.GET, "/merchant/shop-applications/mine").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/merchant/shop-applications/*").authenticated()
                        .requestMatchers("/merchant/**").hasAnyRole("MERCHANT", "ADMIN")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, 401, "未登录或 access token 无效"))
                        .accessDeniedHandler((request, response, exception) ->
                                writeError(response, 403, "没有访问权限"))
                )
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt
                                .decoder(accessJwtDecoder)
                                .jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, 401, "access token 无效或已过期"))
                );
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // 学习环境先允许所有来源；上线时改一下专属的前端域名就行。
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private void writeError(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Result.fail(message));
    }
}
