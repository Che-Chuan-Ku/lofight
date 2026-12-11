package net.daywar.account.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.ECKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SigningKeyLoaderTest {

    private static final Path DEV_KEY = Path.of("dev/dev-only-es256.pem");

    @Test
    void missingKeyFailsStartup() {
        assertThatThrownBy(() -> SigningKeyLoader.load("", "", false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ACCOUNT_JWT_PRIVATE_KEY");
        assertThatThrownBy(() -> SigningKeyLoader.load(null, null, true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void devKeyIsRefusedUnlessAllowed() {
        assertThatThrownBy(() -> SigningKeyLoader.load(null, DEV_KEY.toString(), false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("development");
        ECKey key = SigningKeyLoader.load(null, DEV_KEY.toString(), true);
        assertThat(key.getKeyID()).isEqualTo(SigningKeyLoader.DEV_KEY_ID);
    }

    @Test
    void acceptsRawEscapedAndBase64Pem() throws Exception {
        String pem = Files.readString(DEV_KEY, StandardCharsets.US_ASCII);
        String escaped = pem.replace("\n", "\\n");
        String b64 = Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
        for (String form : new String[] {pem, escaped, b64}) {
            assertThat(SigningKeyLoader.load(form, null, true).getKeyID()).isEqualTo(SigningKeyLoader.DEV_KEY_ID);
        }
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> SigningKeyLoader.load("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----", null, true))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SigningKeyLoader.load("hello", null, true)).isInstanceOf(IllegalStateException.class);
    }
}
