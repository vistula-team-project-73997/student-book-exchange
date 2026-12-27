package exchange;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import java.util.Locale;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @Bean BCryptPasswordEncoder passwords() { return new BCryptPasswordEncoder(11); }

    @Bean UserDetailsService users(JdbcTemplate db) {
        return name -> db.query("SELECT * FROM members WHERE handle=?", (rs,i) ->
            User.withUsername(rs.getString("handle")).password(rs.getString("password_hash"))
                .roles("STUDENT").build(), name.toLowerCase(Locale.ROOT))
            .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Unknown student"));
    }

    @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a
            .requestMatchers("/", "/index.html", "/style.css", "/app.js", "/error",
                "/api/session", "/api/register", "/api/health").permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/books").permitAll()
            .anyRequest().authenticated())
            .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                "default-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")))
            .formLogin(f -> f.loginProcessingUrl("/api/login")
                .successHandler((r,s,u) -> s.setStatus(204))
                .failureHandler((r,s,e) -> s.setStatus(401)))
            .logout(l -> l.logoutUrl("/api/logout").logoutSuccessHandler((r,s,u) -> s.setStatus(204)))
            .exceptionHandling(e -> e.authenticationEntryPoint((r,s,x) -> s.setStatus(401)))
            .build();
    }
}
