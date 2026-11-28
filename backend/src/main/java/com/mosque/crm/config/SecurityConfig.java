package com.mosque.crm.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.mosque.crm.security.JwtRequestFilter;

import jakarta.servlet.DispatcherType;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Autowired
    private JwtRequestFilter jwtRequestFilter;

    @Value("${cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .authorizeHttpRequests(auth -> auth
                // Allow ERROR/FORWARD dispatches so real 400s aren't rewritten as blank 403s
                .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                // Public endpoints (login, password reset)
                .requestMatchers("/auth/**").permitAll()
                // WebSocket endpoint (STOMP-level auth via StompAuthChannelInterceptor)
                .requestMatchers("/ws/**").permitAll()
                // Public membership terms for signup pages
                .requestMatchers(HttpMethod.GET, "/membership-terms/public/*/current").permitAll()
                // Public membership application and registration completion
                .requestMatchers("/join-requests/apply", "/join-requests/validate-token", "/join-requests/complete-registration").permitAll()
                // WAHA inbound webhook — authenticated with a shared secret inside the handler
                .requestMatchers(HttpMethod.POST, "/whatsapp/webhook").permitAll()
                // Scheduler and WhatsApp management are platform-wide.
                .requestMatchers("/schedulers", "/schedulers/**", "/whatsapp", "/whatsapp/**")
                    .hasAuthority("SUPER_ADMIN")
                .requestMatchers("/admin/members/accounts", "/admin/members/accounts/**")
                    .hasAnyAuthority("ADMIN", "SUPER_ADMIN")
                // Public business directory on org subdomain
                .requestMatchers(HttpMethod.GET, "/business-directory/public/**").permitAll()
                // Public general-event details and self-registration (optional JWT for member opt-in)
                .requestMatchers(HttpMethod.GET, "/general-events/public/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/general-events/public/**").permitAll()
                // Per-registration manage link (edit contact + answers without login)
                .requestMatchers(HttpMethod.PUT, "/general-events/public/**").permitAll()
                // Public country reference list for registration form
                .requestMatchers("/countries/**").permitAll()
                // Public member guide PDF (linked from welcome messages, no personal data)
                .requestMatchers(HttpMethod.GET, "/public/manuals/**").permitAll()
                // Public business category vocabulary for directory forms/filters
                .requestMatchers(HttpMethod.GET, "/business-categories", "/business-categories/**").permitAll()
                // Read-only display configurations (APP_NAME, DATE_FORMAT) needed on the login page
                .requestMatchers(HttpMethod.GET, "/configurations/{key}").permitAll()
                // Public subscription plan catalog (used by marketing site)
                .requestMatchers(HttpMethod.GET, "/subscription/plans", "/subscription/plans/*", "/subscription/features").permitAll()
                // Current-user context endpoint (any authenticated user)
                .requestMatchers("/me/**").authenticated()
                // All other endpoints require authentication;
                // fine-grained permission checks are enforced via
                // @PreAuthorize("@auth.hasPermission(...)") at method level
                .anyRequest().authenticated()
            )
            .headers(headers -> headers
                .frameOptions(frame -> frame.deny())
                .contentTypeOptions(contentType -> contentType.disable())
                .xssProtection(xss -> xss.disable())
                .httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(31536000)
                )
            )
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .addFilterBefore(jwtRequestFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        
        // Parse allowed origins from environment/config
        // Format: comma-separated list (e.g., "http://localhost:3000,https://app.organization.com")
        String[] origins = allowedOrigins.split(",");
        configuration.setAllowedOrigins(Arrays.asList(origins));
        
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-Organization-Id"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }
}
