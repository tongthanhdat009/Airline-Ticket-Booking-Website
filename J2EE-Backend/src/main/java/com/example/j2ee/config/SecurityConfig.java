package com.example.j2ee.config;

import com.example.j2ee.jwt.JwtFilter;
import com.example.j2ee.security.DynamicAdminAuthorizationManager;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.List;

@Configuration
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final UserDetailsService userDetailsService;
    private final UserDetailsService adminDetailsService;
    private final OAuth2SuccessHandler oAuth2SuccessHandler;
    private final OAuth2FailureHandler oAuth2FailureHandler;
    private final PasswordEncoder passwordEncoder;
    private final DynamicAdminAuthorizationManager dynamicAdminAuthManager;
    private final AuthRateLimitFilter authRateLimitFilter;
    private final Environment environment;

    public SecurityConfig(
            @Lazy JwtFilter jwtFilter,
            @Lazy @Qualifier("userAccountDetailsService") UserDetailsService userDetailsService,
            @Lazy @Qualifier("adminAccountDetailsService") UserDetailsService adminDetailsService,
            OAuth2SuccessHandler oAuth2SuccessHandler,
            OAuth2FailureHandler oAuth2FailureHandler,
            PasswordEncoder passwordEncoder,
        DynamicAdminAuthorizationManager dynamicAdminAuthManager,
        AuthRateLimitFilter authRateLimitFilter,
        Environment environment
    ) {
        this.jwtFilter = jwtFilter;
        this.userDetailsService = userDetailsService;
        this.adminDetailsService = adminDetailsService;
        this.oAuth2SuccessHandler = oAuth2SuccessHandler;
        this.oAuth2FailureHandler = oAuth2FailureHandler;
        this.passwordEncoder = passwordEncoder;
        this.dynamicAdminAuthManager = dynamicAdminAuthManager;
        this.authRateLimitFilter = authRateLimitFilter;
        this.environment = environment;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Đọc danh sách allowed origins từ biến môi trường
        // Mặc định: localhost + production domains
        String corsOrigins = environment.getProperty("CORS_ALLOWED_ORIGINS",
                "http://localhost:3000,http://localhost:5173,https://jadt-airline.io.vn,https://www.jadt-airline.io.vn");

        List<String> allowedOrigins = Arrays.asList(corsOrigins.split(","));
        configuration.setAllowedOriginPatterns(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Authorization"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                .authorizeHttpRequests(auth -> auth
                        // CORS preflight OPTIONS
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // Public endpoints - KHÁCH HÀNG
                        .requestMatchers("/dangky", "/dangky/**", "/check-email", "/check-phone").permitAll()
                        .requestMatchers("/dangnhap/**").permitAll()
                        .requestMatchers("/current-user").permitAll()
                        .requestMatchers("/dangxuat").permitAll()
                        // Public endpoints - QUẢN TRỊ VIÊN
                        .requestMatchers("/admin/dangnhap/**").permitAll()
                        .requestMatchers("/admin/current-user").permitAll()
                        .requestMatchers("/admin/dangxuat").permitAll()
                        // Public endpoints - AUTH (email verification, forgot password)
                        .requestMatchers("/auth/**").permitAll()
                        .requestMatchers("/forgot-password/**").permitAll()
                        // OAuth2
                        .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Check-in, Booking, Coupon, Services, Chat endpoints
                        // Fix D-9/D-10: chỉ giữ ẩn danh cho tạo booking + tra cứu bằng
                        // mã kèm tên (proof-of-knowledge); các endpoint đọc/hủy theo ID
                        // số phải đăng nhập + kiểm tra ownership trong controller.
                        .requestMatchers(HttpMethod.POST, "/client/datcho/create").permitAll()
                        .requestMatchers(HttpMethod.GET, "/client/datcho/search").permitAll()
                        // Xác nhận thanh toán thường: cho phép ẩn danh, tự bảo vệ bằng
                        // ownership (đã đăng nhập) hoặc confirm token dùng 1 lần (khách vãng lai)
                        .requestMatchers(HttpMethod.POST, "/client/thanhtoan/*/xac-nhan").permitAll()
                        .requestMatchers("/checkin/**", "/client/khuyenmai/**", "/client/dichvu/**").permitAll()
                        .requestMatchers("/chat/start", "/chat/message", "/chat/history/**", "/chat/session/**").permitAll()
                        .requestMatchers("/advisor/**").permitAll()
                        .requestMatchers("/chat/admin/**").access(dynamicAdminAuthManager)
                        // AI Chat suggestion (admin only)
                        .requestMatchers("/ai-chat/**").access(dynamicAdminAuthManager)
                        // Static resources
                        .requestMatchers("/ai/**", "/static/**").permitAll()
                        .requestMatchers("/admin/dashboard/dichvu/anh/**", "/admin/dashboard/dichvu/luachon/anh/**").permitAll()
                        // NOTE: /admin/dashboard/chuyenbay/** KHÔNG permitAll ở đây:
                        // mọi endpoint đều có @RequirePermission nên rule permitAll sẽ
                        // chết (AOP chạy sau security filter). Quyền do
                        // /admin/dashboard/** + DynamicAdminAuthorizationManager quyết định.
                        .requestMatchers("/ws/**", "/countries/**").permitAll()
                        // Admin endpoints (dynamic authorization based on roles in JWT)
                        .requestMatchers("/admin/dashboard/**", "/admin/datcho/**").access(dynamicAdminAuthManager)
                        .requestMatchers("/admin/audit-logs/**", "/admin/dangxuat/all").access(dynamicAdminAuthManager)
                        .requestMatchers("/admin/odoo/**").access(dynamicAdminAuthManager)
                        // Public API endpoints (dropdown data, no auth required)
                        .requestMatchers("/sanbay/**").permitAll()
                        .requestMatchers("/hangve/**").permitAll()
                        // Tin tức công khai cho trang customer (chỉ bài đã xuất bản)
                        .requestMatchers(HttpMethod.GET, "/tintuc/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/tintuc/*/view").permitAll()
                        // Export read-only cho odoo-connector-service (tự kiểm tra X-Source-Token trong controller)
                        .requestMatchers("/internal/export/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/internal/odoo/snapshots").permitAll()
                        .anyRequest().authenticated()
                )

                .exceptionHandling(e -> e
                        .authenticationEntryPoint(restAuthEntryPoint())
                        .accessDeniedHandler(restAccessDeniedHandler())
                )

                .httpBasic(h -> h.disable())
                .formLogin(f -> f.disable())
                .oauth2Login(oauth2 -> oauth2
                        .successHandler(oAuth2SuccessHandler)
                        .failureHandler(oAuth2FailureHandler)
                )

                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // Anchor phải là filter chuẩn của Spring Security (không dùng custom filter làm mốc)
                .addFilterBefore(authRateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    AuthenticationEntryPoint restAuthEntryPoint() {
        return (request, response, ex) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // 401
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"success\":false,\"message\":\"Phiên đăng nhập hết hạn hoặc chưa đăng nhập\",\"data\":null}");
        };
    }

    @Bean
    AccessDeniedHandler restAccessDeniedHandler() {
        return (request, response, ex) -> {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN); // 403
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"success\":false,\"message\":\"Bạn không có quyền truy cập tài nguyên này\",\"data\":null}");
        };
    }

    @Bean
    public DaoAuthenticationProvider adminAuthenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(adminDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public DaoAuthenticationProvider userAuthenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return new ProviderManager(
                adminAuthenticationProvider(),
                userAuthenticationProvider()
        );
    }
}
