package com.logiflow.notification.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/** Local RSA issuer used only by tests; publishes public keys over real HTTP. */
public final class TestJwtIssuer implements AutoCloseable {

    private final RSAKey signingKey = generateKey("jwt-validation-key");
    private final RSAKey wrongSigningKey = generateKey("wrong-signing-key");
    private final AtomicInteger jwksRequests = new AtomicInteger();
    private final HttpServer server;

    public TestJwtIssuer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] publicJwks = new JWKSet(signingKey.toPublicJWK())
                    .toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/realms/test/protocol/openid-connect/certs", exchange -> {
                try {
                    jwksRequests.incrementAndGet();
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, publicJwks.length);
                    try (var body = exchange.getResponseBody()) {
                        body.write(publicJwks);
                    }
                } finally {
                    exchange.close();
                }
            });
            server.start();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start local JWKS server", e);
        }
    }

    public String issuer() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/test";
    }

    public String jwksUri() {
        return issuer() + "/protocol/openid-connect/certs";
    }

    public int jwksRequestCount() {
        return jwksRequests.get();
    }

    public String sign(JWTClaimsSet claims) throws JOSEException {
        return sign(claims, signingKey);
    }

    public String signWithIncorrectKey(JWTClaimsSet claims) throws JOSEException {
        return sign(claims, wrongSigningKey);
    }

    private String sign(JWTClaimsSet claims, RSAKey key) throws JOSEException {
        // Always advertise the trusted kid so wrong-key tests isolate the signature.
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .type(JOSEObjectType.JWT)
                        .keyID(signingKey.getKeyID())
                        .build(),
                claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static RSAKey generateKey(String keyId) {
        try {
            return new RSAKeyGenerator(2048).keyID(keyId).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot generate test RSA key", e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
