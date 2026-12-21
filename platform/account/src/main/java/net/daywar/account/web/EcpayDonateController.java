package net.daywar.account.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import net.daywar.account.sponsor.EcpayDonateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ECPay streamer-donation ReturnURL (no token, no cookie, no Origin / X-DW-Auth check: authenticated by decryption and
 * CheckMacValue only). Ported from DAYWAR ver.S EcpayDonateController. The outer body is
 * application/x-www-form-urlencoded or JSON; the answer is plain text "1|OK" (anything else makes ECPay resend).
 * The old public URL /api/csg/v1/ecpay/donate-notify (still configured in the ECPay back office) is rewritten to this
 * path by the platform nginx (platform/nginx/default.conf.template).
 */
@RestController
@RequestMapping("/api/acct/v1/ecpay")
public class EcpayDonateController {

    private static final Logger log = LoggerFactory.getLogger(EcpayDonateController.class);
    private static final String TOO_LARGE = "0|TooLarge";
    private static final int MAX_FIELDS = 40;
    private static final int MAX_BODY_CHARS = 8 * 1024;
    private static final MediaType PLAIN_TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final EcpayDonateService service;
    private final ObjectMapper objectMapper;

    public EcpayDonateController(EcpayDonateService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/donate-notify")
    public ResponseEntity<String> receive(HttpServletRequest request) throws IOException {
        String merchantId;
        String data;
        String mac;
        String contentType = request.getContentType() == null ? "" : request.getContentType().toLowerCase(Locale.ROOT);
        if (contentType.startsWith("application/json")) {
            byte[] raw = request.getInputStream().readNBytes(MAX_BODY_CHARS * 4 + 1);
            String text = new String(raw, StandardCharsets.UTF_8);
            if (text.length() > MAX_BODY_CHARS) {
                return plainText(TOO_LARGE);
            }
            JsonNode node;
            try {
                node = objectMapper.readTree(text);
            } catch (JsonProcessingException ex) {
                return plainText(EcpayDonateService.Result.BAD_REQUEST.body());
            }
            if (node == null || !node.isObject()) {
                return plainText(EcpayDonateService.Result.BAD_REQUEST.body());
            }
            merchantId = textOf(node.get("MerchantID"));
            data = textOf(node.get("Data"));
            mac = textOf(node.get("CheckMacValue"));
        } else {
            Map<String, String[]> parameters = request.getParameterMap();
            if (parameters.size() > MAX_FIELDS) {
                return plainText(TOO_LARGE);
            }
            int chars = 0;
            for (Map.Entry<String, String[]> entry : parameters.entrySet()) {
                for (String value : entry.getValue()) {
                    chars += entry.getKey().length() + value.length();
                }
            }
            if (chars > MAX_BODY_CHARS) {
                return plainText(TOO_LARGE);
            }
            merchantId = single(parameters, "MerchantID");
            data = single(parameters, "Data");
            mac = single(parameters, "CheckMacValue");
        }
        String body = service.handle(merchantId, data, mac).body();
        if (!"1|OK".equals(body)) {
            log.warn("ecpay_donate_rejected response={}", body);
        }
        return plainText(body);
    }

    /** A repeated field name can never be authentic: treated as missing. */
    private static String single(Map<String, String[]> parameters, String name) {
        String[] values = parameters.get(name);
        return values != null && values.length == 1 ? values[0] : null;
    }

    private static String textOf(JsonNode node) {
        return node == null || !node.isValueNode() || node.isNull() ? null : node.asText();
    }

    private static ResponseEntity<String> plainText(String body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(PLAIN_TEXT_UTF8).body(body);
    }
}
