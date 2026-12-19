package com.arrowdatatech.adt_production_report.config;

import com.arrowdatatech.adt_production_report.auth.service.CustomUserDetailsService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final CustomUserDetailsService userDetailsService;
    private final CorsConfigurationSource corsConfigurationSource;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) -> {
                response.setStatus(401);
                response.setContentType("application/json");
                response.getWriter().write("{\"success\":false,\"error\":\"Authentication required\"}");
            }))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/index.html", "/static/**", "/*.ico", "/*.json", "/*.png", "/image/**", "/images/**",
                        "/about", "/services/**", "/contact", "/careers", "/sitemap", "/workwise", "/workwise/**").permitAll()
                .requestMatchers(HttpMethod.GET,
                     "/pdfjs/pdf.min.mjs",
                     "/pdfjs/pdf.worker.min.mjs").permitAll()        
                
                // 2. PUBLIC API ENDPOINTS
                .requestMatchers("/api/auth/login", "/api/auth/refresh", "/api/auth/logout", "/api/users/top-performers", "/api/settings/public").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/media/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/public/contact").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/public/careers/apply").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/public/careers/openings").permitAll()
                
                // 3. SWAGGER UI
                .requestMatchers("/swagger-ui/**", "/api-docs/**", "/swagger-ui.html").permitAll()
                
                // 4. SECURE API ENDPOINTS
                .requestMatchers("/api/salary-credit", "/api/salary-credit/**", "/api/payroll-bank", "/api/payroll-bank/**").hasRole("Admin")
                .requestMatchers("/api/users/reset-password").authenticated()
                .requestMatchers("/api/users/approvers").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/users").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/users/**").hasAnyAuthority("ROLE_Admin", "ROLE_Manager", "ROLE_Team Leader", "employees.view")
                .requestMatchers("/api/users", "/api/users/**").hasAnyAuthority("ROLE_Admin", "ROLE_Manager", "employees.create", "employees.update", "employees.delete", "employees.manage_roles")
                .requestMatchers("/api/attendance/summary/**", "/api/invoices/**", "/api/bank-accounts/**", "/api/settings/**").hasAnyAuthority("ROLE_Admin", "invoices.view", "invoices.create", "invoices.update", "invoices.delete", "settings.view", "settings.update")
                .requestMatchers("/api/roles/**").hasAnyAuthority("ROLE_Admin", "ROLE_Dev-role", "ROLE_DEV-role", "ROLE_dev-role", "ROLE_Dev-Developer", "roles.view", "roles.create", "roles.update", "roles.delete")
                .requestMatchers(HttpMethod.GET, "/api/projects", "/api/projects/**", "/api/processes", "/api/processes/**", "/api/shifts", "/api/shifts/**").authenticated()
                .requestMatchers("/api/projects", "/api/projects/**", "/api/processes/**", "/api/shifts/**").hasAnyAuthority("ROLE_Admin", "ROLE_Manager", "projects.create", "projects.update", "projects.delete", "processes.manage", "shifts.manage")
                .requestMatchers("/api/activity-logs/**").hasAnyAuthority("ROLE_Admin", "ROLE_Manager", "ROLE_Team Leader", "activity_logs.view")
                .requestMatchers("/api/tasks/my-tasks", "/api/tasks/server-path/**").authenticated()
                // Scoped controller guards enforce current Production / Work Details grants.
                .requestMatchers(HttpMethod.GET, "/api/jobs/production/search", "/api/jobs/reference-types").authenticated()
                .requestMatchers("/api/jobs/production/work-details/**", "/api/jobs/*/production/work-details", "/api/jobs/*/production/work-details/**").authenticated()
                // Exact checklist routes; service checks reviewer ownership on every write.
                .requestMatchers(HttpMethod.GET, "/api/validation-checklists/*", "/api/validation-checklists/*/report", "/api/jobs/*/production/validation-checklist").authenticated()
                .requestMatchers(HttpMethod.PUT, "/api/validation-checklists/*", "/api/jobs/*/production/validation-checklist").authenticated()
                .requestMatchers("/api/tasks/**", "/api/jobs/**", "/api/reports/**").hasAnyAuthority("ROLE_Admin", "ROLE_Manager", "ROLE_Team Leader", "tasks.create", "tasks.update", "tasks.delete", "jobs.create", "jobs.update", "jobs.delete", "reports.view", "developer_reports.view")
                .requestMatchers("/api/chat/admin/**").hasAnyAuthority("ROLE_Admin", "chat_monitor.view", "chat_monitor.delete")
                .requestMatchers("/api/chat/**", "/api/workwise/**", "/api/leave/**", "/api/notifications/**", "/api/timelog/**").authenticated()
                .requestMatchers("/api/user-page-access/**").hasAnyAuthority("ROLE_Admin", "ROLE_Dev-role", "ROLE_DEV-role", "ROLE_dev-role", "ROLE_Dev-Developer", "roles.view", "roles.update", "page_access.view")
                .requestMatchers("/api/admin/contact/**").hasAnyAuthority("ROLE_Admin", "contact_inquiries.view", "contact_inquiries.update", "contact_inquiries.delete")
                .requestMatchers("/api/admin/careers/**").hasAnyAuthority("ROLE_Admin", "career_applications.view", "career_applications.create", "career_applications.update", "career_applications.delete")
                
                // Everything else requires authentication
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
            .authenticationProvider(authenticationProvider());

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}