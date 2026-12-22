package com.jobstar.auth.config;

import com.jobstar.auth.security.JwtKeyProvider;
import com.jobstar.auth.security.JwtService;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JwtConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    JwtKeyProvider jwtKeyProvider(@Value("${jwt.private-key-path}") String privateKeyPath) {
        return JwtKeyProvider.fromPemFile(Path.of(privateKeyPath));
    }

    @Bean
    JwtService jwtService(JwtKeyProvider keyProvider, @Value("${jwt.access-ttl}") Duration accessTtl, Clock clock) {
        return new JwtService(keyProvider, accessTtl, clock);
    }
}
