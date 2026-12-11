package net.daywar.account.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads the ES256 (P-256) signing key from PEM text. Accepts PKCS#8 ("BEGIN PRIVATE KEY", what
 * {@code openssl genpkey} writes) and SEC1 ("BEGIN EC PRIVATE KEY"); the key must embed its public point, which both
 * OpenSSL formats do. The key id is the RFC 7638 thumbprint, so it changes exactly when the key changes.
 *
 * <p>Never generates a key: a missing or unusable key is a startup failure.
 */
public final class SigningKeyLoader {

    /** RFC 7638 thumbprint of platform/account/dev/dev-only-es256.pem, the public development key. */
    public static final String DEV_KEY_ID = "aDbf2s1JlE2P3waYJtgAlqKS5GD94_vRJBqmZ91E5ic";

    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN (EC )?PRIVATE KEY-----([A-Za-z0-9+/=\\s]+)-----END (EC )?PRIVATE KEY-----");

    private SigningKeyLoader() {
    }

    public static ECKey load(String pemValue, String pemFile, boolean allowDevKey) {
        String text = pemValue == null ? "" : pemValue.trim();
        if (text.isEmpty() && pemFile != null && !pemFile.isBlank()) {
            try {
                text = Files.readString(Path.of(pemFile.trim()), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY_FILE cannot be read: " + pemFile.trim());
            }
        }
        if (text.isBlank()) {
            throw new IllegalStateException(
                    "ACCOUNT_JWT_PRIVATE_KEY (or ACCOUNT_JWT_PRIVATE_KEY_FILE) is not set; see deploy/env.example");
        }
        ECKey key = parse(text);
        if (DEV_KEY_ID.equals(key.getKeyID()) && !allowDevKey) {
            throw new IllegalStateException(
                    "the public development signing key is configured; set a real ACCOUNT_JWT_PRIVATE_KEY "
                            + "(ACCOUNT_ALLOW_DEV_KEY=true is for local runs only)");
        }
        return key;
    }

    static ECKey parse(String raw) {
        String text = raw.replace("\\n", "\n").replace("\r", "");
        if (!text.contains("-----BEGIN")) {
            // Whole PEM file base64-encoded on one line (convenient for .env files).
            try {
                text = new String(Base64.getMimeDecoder().decode(text.trim()), StandardCharsets.US_ASCII);
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY is neither PEM nor base64-encoded PEM");
            }
        }
        Matcher m = PEM.matcher(text);
        if (!m.find()) {
            throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: no EC PRIVATE KEY / PRIVATE KEY block found");
        }
        byte[] der = Base64.getMimeDecoder().decode(m.group(2).replaceAll("\\s", ""));
        byte[] sec1 = m.group(1) != null ? der : sec1FromPkcs8(der);
        return fromSec1(sec1);
    }

    private static byte[] sec1FromPkcs8(byte[] der) {
        // PrivateKeyInfo ::= SEQUENCE { version INTEGER, algorithm AlgorithmIdentifier, privateKey OCTET STRING }
        Der seq = Der.read(der, 0).expect(0x30);
        int pos = seq.start;
        Der version = Der.read(der, pos).expect(0x02);
        Der algorithm = Der.read(der, version.end).expect(0x30);
        Der privateKey = Der.read(der, algorithm.end).expect(0x04);
        return Arrays.copyOfRange(der, privateKey.start, privateKey.end);
    }

    private static ECKey fromSec1(byte[] der) {
        // ECPrivateKey ::= SEQUENCE { version 1, privateKey OCTET STRING, [0] parameters OPTIONAL, [1] publicKey OPTIONAL }
        Der seq = Der.read(der, 0).expect(0x30);
        Der version = Der.read(der, seq.start).expect(0x02);
        Der scalar = Der.read(der, version.end).expect(0x04);
        byte[] publicPoint = null;
        int pos = scalar.end;
        while (pos < seq.end) {
            Der field = Der.read(der, pos);
            if (field.tag == 0xA1) {
                Der bits = Der.read(der, field.start).expect(0x03);
                // First content byte of a BIT STRING = number of unused bits (0), then 0x04 || X || Y.
                publicPoint = Arrays.copyOfRange(der, bits.start + 1, bits.end);
            }
            pos = field.end;
        }
        byte[] d = Arrays.copyOfRange(der, scalar.start, scalar.end);
        if (d.length != 32) {
            throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY must be a P-256 key (ES256)");
        }
        if (publicPoint == null || publicPoint.length != 65 || publicPoint[0] != 0x04) {
            throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY must embed its public key; generate it with "
                    + "openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256");
        }
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec spec = parameters.getParameterSpec(ECParameterSpec.class);
            KeyFactory factory = KeyFactory.getInstance("EC");
            ECPrivateKey privateKey = (ECPrivateKey) factory.generatePrivate(
                    new ECPrivateKeySpec(new BigInteger(1, d), spec));
            ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(publicPoint, 1, 33)),
                    new BigInteger(1, Arrays.copyOfRange(publicPoint, 33, 65)));
            ECPublicKey publicKey = (ECPublicKey) factory.generatePublic(new ECPublicKeySpec(w, spec));
            assertPair(privateKey, publicKey);
            return new ECKey.Builder(Curve.P_256, publicKey)
                    .privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.ES256)
                    .keyIDFromThumbprint()
                    .build();
        } catch (GeneralSecurityException | JOSEException ex) {
            throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY is not a usable P-256 key");
        }
    }

    private static void assertPair(ECPrivateKey privateKey, ECPublicKey publicKey) throws GeneralSecurityException {
        byte[] probe = "daywar-account-key-check".getBytes(StandardCharsets.US_ASCII);
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(probe);
        byte[] signature = signer.sign();
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(publicKey);
        verifier.update(probe);
        if (!verifier.verify(signature)) {
            throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: embedded public key does not match");
        }
    }

    /** Minimal DER TLV reader (definite lengths only, which is all DER allows). */
    private record Der(int tag, int start, int end) {

        static Der read(byte[] buf, int pos) {
            if (pos + 2 > buf.length) {
                throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: truncated key");
            }
            int tag = buf[pos] & 0xFF;
            int len = buf[pos + 1] & 0xFF;
            int start = pos + 2;
            if (len >= 0x80) {
                int n = len & 0x7F;
                if (n == 0 || n > 3 || start + n > buf.length) {
                    throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: malformed key");
                }
                len = 0;
                for (int i = 0; i < n; i++) {
                    len = (len << 8) | (buf[start + i] & 0xFF);
                }
                start += n;
            }
            if (start + len > buf.length) {
                throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: truncated key");
            }
            return new Der(tag, start, start + len);
        }

        Der expect(int expectedTag) {
            if (tag != expectedTag) {
                throw new IllegalStateException("ACCOUNT_JWT_PRIVATE_KEY: unexpected key structure");
            }
            return this;
        }
    }
}
