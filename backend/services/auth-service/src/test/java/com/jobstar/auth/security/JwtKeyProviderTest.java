package com.jobstar.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.RSAKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JwtKeyProviderTest {

    private static String pkcs8Pem(KeyPair pair) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(pair.getPrivate().getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----\n";
    }

    @Test
    void loadsPkcs8PemAndDerivesMatchingPublicKey(@TempDir Path dir) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        Path file = dir.resolve("key.pem");
        Files.writeString(file, pkcs8Pem(pair));

        JwtKeyProvider provider = JwtKeyProvider.fromPemFile(file);

        RSAKey loaded = provider.signingKey();
        assertThat(loaded.toRSAPublicKey().getModulus()).isEqualTo(((java.security.interfaces.RSAPublicKey) pair.getPublic()).getModulus());
        assertThat(loaded.getKeyID()).isNotBlank();
    }

    @Test
    void publicJwkSetNeverExposesPrivateParts(@TempDir Path dir) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        Path file = dir.resolve("key.pem");
        Files.writeString(file, pkcs8Pem(generator.generateKeyPair()));

        String json = JwtKeyProvider.fromPemFile(file).publicJwkSet().toString();

        assertThat(json).contains("\"kty\":\"RSA\"", "\"use\":\"sig\"", "\"alg\":\"RS256\"", "\"kid\"");
        assertThat(json).doesNotContain("\"d\"", "\"p\"", "\"q\"", "\"dp\"", "\"dq\"", "\"qi\"");
    }

    @Test
    void missingFileFailsFast(@TempDir Path dir) {
        assertThatThrownBy(() -> JwtKeyProvider.fromPemFile(dir.resolve("missing.pem")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void malformedPemFailsFast(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("bad.pem");
        Files.writeString(file, "-----BEGIN PRIVATE KEY-----\nnot base64!\n-----END PRIVATE KEY-----\n");

        assertThatThrownBy(() -> JwtKeyProvider.fromPemFile(file)).isInstanceOf(IllegalStateException.class);
    }
}
