package ai.documind;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class Security {
    @Bean SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http.csrf(c -> c.disable()) // bearer tokens, no cookies
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers("/", "/index.html", "/assets/**", "/api/auth/**", "/error").permitAll().anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults())).build();
    }
    private static SecretKeySpec key(String s) {
        if (s.getBytes().length < 32) throw new IllegalStateException("JWT_SECRET needs 32+ characters");
        return new SecretKeySpec(s.getBytes(), "HmacSHA256");
    }
    @Bean JwtDecoder decoder(@Value("${jwt.secret}") String s) {
        return NimbusJwtDecoder.withSecretKey(key(s)).macAlgorithm(MacAlgorithm.HS256).build();
    }
    @Bean JwtEncoder encoder(@Value("${jwt.secret}") String s) { return new NimbusJwtEncoder(new ImmutableSecret<>(key(s))); }
    @Bean BCryptPasswordEncoder passwords() { return new BCryptPasswordEncoder(); }
}
