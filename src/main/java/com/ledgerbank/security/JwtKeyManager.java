package com.ledgerbank.security;

import com.ledgerbank.config.AppProperties;
import com.ledgerbank.repository.RevokedTokenRepository;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Component
public class JwtKeyManager {

    private final RSAPublicKey publicKey;
    private final RSAPrivateKey privateKey;
    private final String keyId;
    private final RSAKey rsaJwk;
    private final JWKSet publicJwkSet;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public JwtKeyManager(AppProperties appProperties, RevokedTokenRepository revokedTokenRepository) {
        AppProperties.Jwt jwtProps = appProperties.getSecurity().getJwt();
        KeyPair keyPair = loadOrGenerateKeyPair(jwtProps.getPublicKeyPem(), jwtProps.getPrivateKeyPem());
        this.publicKey = (RSAPublicKey) keyPair.getPublic();
        this.privateKey = (RSAPrivateKey) keyPair.getPrivate();
        this.keyId = computeKeyId(this.publicKey);

        this.rsaJwk = new RSAKey.Builder(this.publicKey)
                .privateKey(this.privateKey)
                .keyID(this.keyId)
                .build();
        this.publicJwkSet = new JWKSet(this.rsaJwk.toPublicJWK());

        JWKSource<SecurityContext> jwkSource = new ImmutableJWKSet<>(new JWKSet(this.rsaJwk));
        this.jwtEncoder = new NimbusJwtEncoder(jwkSource);

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(this.publicKey).build();
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(jwtProps.getIssuer()),
                new RevokedTokenValidator(revokedTokenRepository)
        );
        decoder.setJwtValidator(validator);
        this.jwtDecoder = decoder;
    }

    public JwtEncoder getJwtEncoder() {
        return jwtEncoder;
    }

    public JwtDecoder getJwtDecoder() {
        return jwtDecoder;
    }

    public JWKSet getPublicJwkSet() {
        return publicJwkSet;
    }

    public String getKeyId() {
        return keyId;
    }

    private static KeyPair loadOrGenerateKeyPair(String publicPem, String privatePem) {
        if (publicPem != null && !publicPem.isBlank() && privatePem != null && !privatePem.isBlank()) {
            try {
                KeyFactory keyFactory = KeyFactory.getInstance("RSA");
                byte[] pubBytes = decodePem(publicPem, "PUBLIC KEY");
                byte[] privBytes = decodePem(privatePem, "PRIVATE KEY");
                RSAPublicKey pub = (RSAPublicKey) keyFactory.generatePublic(new X509EncodedKeySpec(pubBytes));
                RSAPrivateKey priv = (RSAPrivateKey) keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
                return new KeyPair(pub, priv);
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to parse configured RSA JWT keys", ex);
            }
        }
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate RSA-2048 keypair", ex);
        }
    }

    private static byte[] decodePem(String pem, String label) {
        String normalized = pem
                .replace("-----BEGIN " + label + "-----", "")
                .replace("-----END " + label + "-----", "")
                .replaceAll("\\s+", "");
        return Base64.getDecoder().decode(normalized);
    }

    private static String computeKeyId(RSAPublicKey publicKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(publicKey.getEncoded());
            return "ledger-" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (Exception ex) {
            return "ledger-rsa-1";
        }
    }
}
