package com.soa.spiriponzi.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.web.filter.RequestContextFilter;

import com.soa.spiriponzi.controller.GoogleAuthController;
import com.soa.spiriponzi.security.GoogleOidcUserService;
import com.soa.spiriponzi.service.AdminMfaService;
import com.soa.spiriponzi.service.EmailService;
import jakarta.mail.MessagingException;
import java.time.Clock;
import lombok.extern.slf4j.Slf4j;

@Configuration
@EnableWebSecurity
@Slf4j
public class SecurityConfig {

    @Autowired
    private UserDetailsService userDetailsService;

    @Bean
    public static PasswordEncoder passwordEncoder(){
        return new BCryptPasswordEncoder();
    }

    @Bean
    public Clock applicationClock() {
        return Clock.systemUTC();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain filterChain(
            HttpSecurity http,
            ObjectProvider<GoogleOidcUserService> googleUsers,
            ObjectProvider<AdminMfaService> adminMfaServices,
            ObjectProvider<EmailService> emailServices,
            SecurityContextRepository securityContextRepository,
            @Value("${app.admin.mfa.email:pierpaolo.pdd@gmail.com}") String adminMfaEmail) throws Exception {
        http.securityContext(context -> context.securityContextRepository(securityContextRepository))
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(request -> {
                    String method = request.getMethod();
                    String path = request.getServletPath();
                    return !("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)
                            || "TRACE".equals(method))
                            && (path.equals("/withdraws") || path.equals("/claims/game")
                                || path.startsWith("/claims/game/") || path.startsWith("/admin/")
                                || path.equals("/promotions") || path.equals("/support")
                                || path.equals("/auth/google/register"));
                }))
                .authorizeHttpRequests((authorize) -> authorize
                        // Pagine accessibili senza login
                        .requestMatchers("/", "/register/**", "/activate", "/resend-activation", "/index", "/faq", "/terms", "/privacy", "/ponzi-university", "/universita-ponzi", "/recover-password/**", "/reset-password/**", "/menu/**",
                                "/callbacks/theoremreach",
                                "/callbacks/cpx",
                                "/callbacks/offerwall",
                                "/earnwall/postback",
                                "/affiliate/click/**",
                                "/auth/google/**", "/oauth2/**", "/login/oauth2/**",
                                "/robots.txt",
                                "/sw.js",
                                "/manifest.webmanifest",
                                "/offline.html",
                                "/sitemap.xml",
                                "/ads.txt",
                                "/img/**", "/js/**", "/css/**", "/webjars/**", "/vendor/**").permitAll()

                        .requestMatchers("/admin/mfa").permitAll()
                        .requestMatchers("/admin", "/admin/**").hasRole("ADMIN")
                        .requestMatchers("/affiliate").hasAnyRole("USER", "ADMIN")
                        .requestMatchers("/**").hasRole("USER")
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .failureHandler((request, response, exception) -> {
                            if (exception instanceof DisabledException) {
                                response.sendRedirect(request.getContextPath() + "/login?unverified");
                                return;
                            }
                            request.getSession(true).setAttribute("loginError", Boolean.TRUE);
                            response.sendRedirect(request.getContextPath() + "/login");
                        })
                        .successHandler((request, response, authentication) -> {
                            boolean isAdmin = authentication.getAuthorities()
                                    .contains(new SimpleGrantedAuthority("ROLE_ADMIN"));
                            if (!isAdmin) {
                                response.sendRedirect(request.getContextPath() + "/dashboard");
                                return;
                            }

                            AdminMfaService adminMfaService = adminMfaServices.getObject();
                            EmailService emailService = emailServices.getObject();
                            var session = request.getSession(true);
                            String verificationCode = adminMfaService.createChallenge(
                                    session, authentication.getName());
                            securityContextRepository.saveContext(
                                    SecurityContextHolder.createEmptyContext(), request, response);
                            SecurityContextHolder.clearContext();
                            try {
                                emailService.sendAdminLoginCode(adminMfaEmail, verificationCode);
                            } catch (MessagingException exception) {
                                adminMfaService.clearChallenge(session);
                                log.error("Unable to send the admin sign-in verification email", exception);
                                response.sendRedirect(request.getContextPath() + "/login?mfaEmailError");
                                return;
                            }
                            response.sendRedirect(request.getContextPath() + "/admin/mfa");
                        })
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutRequestMatcher(new AntPathRequestMatcher("/logout"))
                        .permitAll()
                );

        GoogleOidcUserService googleUserService = googleUsers.getIfAvailable();
        if (googleUserService != null) {
            http.addFilterBefore(new RequestContextFilter(), OAuth2LoginAuthenticationFilter.class);
            http.oauth2Login(oauth -> oauth.loginPage("/login")
                    .userInfoEndpoint(info -> info.oidcUserService(googleUserService))
                    .successHandler((request, response, authentication) ->
                            response.sendRedirect(request.getContextPath() + "/dashboard"))
                    .failureHandler((request, response, exception) -> {
                        if (exception instanceof org.springframework.security.oauth2.core.OAuth2AuthenticationException oauthException) {
                            log.warn("Google sign-in failed: {}", oauthException.getError().getErrorCode());
                        } else {
                            log.warn("Google sign-in failed: {}", exception.getClass().getSimpleName());
                        }
                        if (request.getSession(false) != null) {
                            request.getSession(false).removeAttribute(GoogleAuthController.REGISTRATION_REFERRAL);
                        }
                        boolean registrationNeedsActivation = exception instanceof org.springframework.security.oauth2.core.OAuth2AuthenticationException oauthException
                                && "google_registration_activation_required".equals(oauthException.getError().getErrorCode());
                        boolean needsActivation = exception instanceof org.springframework.security.oauth2.core.OAuth2AuthenticationException oauthException
                                && "account_not_activated".equals(oauthException.getError().getErrorCode());
                        response.sendRedirect(request.getContextPath()
                                + (registrationNeedsActivation ? "/register?googleActivation"
                                        : needsActivation ? "/login?unverified" : "/login?googleError"));
                    }));
        }
        return http.build();
    }

    @Autowired
    public void configureGlobal(AuthenticationManagerBuilder auth) throws Exception {
        auth
                .userDetailsService(userDetailsService)
                .passwordEncoder(passwordEncoder());
    }
}