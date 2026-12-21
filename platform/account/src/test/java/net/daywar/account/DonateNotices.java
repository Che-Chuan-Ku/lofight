package net.daywar.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.daywar.account.sponsor.EcpayDonateCrypto;

/**
 * Plays ECPay for the streamer-donation notification (ported from DAYWAR ver.S EcpayDonateTestClient): builds the
 * encrypted + signed outer body (form or JSON) and posts it to /api/acct/v1/ecpay/donate-notify.
 */
final class DonateNotices {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DonateNotices() {
    }

    /** A prepared notification that can be posted several times unchanged (resend). */
    record Notice(boolean json, String merchantId, String data, String checkMacValue) {
    }

    /** Builder with ECPay-like defaults: paid, TradeStatus 1, signed over the plaintext JSON. */
    static final class Spec {
        String merchantId;
        String innerMerchantId;
        String hashKey;
        String hashIv;
        String tradeNo = "2612160000000001";
        String merchantTradeNo;
        String patronName = "";
        String patronNote = "加油";
        int amount = 100;
        int rtnCode = 1;
        int tradeStatus = 1;
        int simulatePaid = 0;
        boolean json;
        boolean signCiphertext;
        boolean badMac;
        String rawPlaintext;

        Spec(String merchantId, String hashKey, String hashIv) {
            this.merchantId = merchantId;
            this.innerMerchantId = merchantId;
            this.hashKey = hashKey;
            this.hashIv = hashIv;
        }

        Spec trade(String v) { tradeNo = v; return this; }
        Spec patron(String v) { patronName = v; return this; }
        Spec amount(int v) { amount = v; return this; }
        Spec rtnCode(int v) { rtnCode = v; return this; }
        Spec tradeStatus(int v) { tradeStatus = v; return this; }
        Spec simulated() { simulatePaid = 1; return this; }
        Spec json() { json = true; return this; }
        Spec signCiphertext() { signCiphertext = true; return this; }
        Spec badMac() { badMac = true; return this; }
        Spec outerMerchant(String v) { merchantId = v; return this; }
        Spec innerMerchant(String v) { innerMerchantId = v; return this; }
        Spec plaintext(String v) { rawPlaintext = v; return this; }

        Notice build() {
            ObjectNode order = MAPPER.createObjectNode();
            order.put("MerchantTradeNo", merchantTradeNo == null ? "MT" + tradeNo : merchantTradeNo);
            order.put("TradeNo", tradeNo);
            order.put("TradeDate", "2026/12/16 12:25:43");
            order.put("TradeAmt", amount);
            order.put("PaymentType", "TWQR_OPAY");
            order.put("PaymentDate", "2026/12/16 12:26:09");
            order.put("TradeStatus", tradeStatus);
            order.put("ChargeFee", 1.3);
            ObjectNode data = MAPPER.createObjectNode();
            data.put("RtnCode", rtnCode);
            data.put("RtnMsg", "Success");
            data.put("MerchantID", innerMerchantId);
            data.put("DonateURL", "https://p.ecpay.com.tw/43C219A");
            data.set("OrderInfo", order);
            data.put("PatronName", patronName);
            data.put("PatronNote", patronNote);
            data.put("SimulatePaid", simulatePaid);
            data.put("LivestreamURL", "");
            String plain = rawPlaintext != null ? rawPlaintext : data.toString();
            String cipherText = encrypt(plain, hashKey, hashIv);
            String mac = EcpayDonateCrypto.checkMac(signCiphertext ? cipherText : plain, hashKey, hashIv);
            return new Notice(json, merchantId, cipherText, badMac ? "0".repeat(64) : mac);
        }
    }

    static String encrypt(String json, String hashKey, String hashIv) {
        try {
            String urlEncoded = URLEncoder.encode(json, StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(hashKey.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec(hashIv.getBytes(StandardCharsets.UTF_8)));
            return Base64.getEncoder().encodeToString(cipher.doFinal(urlEncoded.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Posts the notice like ECPay does; returns the plain-text answer. */
    static String post(int port, Notice n) {
        String url = "http://localhost:" + port + "/api/acct/v1/ecpay/donate-notify";
        String body;
        String contentType;
        if (n.json()) {
            contentType = "application/json";
            body = "{\"MerchantID\":\"" + n.merchantId() + "\",\"RpHeader\":{\"Timestamp\":1234564848},"
                    + "\"TransCode\":1,\"TransMsg\":\"Success\",\"Data\":\"" + n.data()
                    + "\",\"CheckMacValue\":\"" + n.checkMacValue() + "\"}";
        } else {
            contentType = "application/x-www-form-urlencoded";
            Map<String, String> form = new LinkedHashMap<>();
            form.put("MerchantID", n.merchantId());
            form.put("RpHeader", "{\"Timestamp\":1234564848}");
            form.put("TransCode", "1");
            form.put("TransMsg", "Success");
            form.put("Data", n.data());
            form.put("CheckMacValue", n.checkMacValue());
            body = form.entrySet().stream()
                    .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                            + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .collect(Collectors.joining("&"));
        }
        try {
            HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200 || !r.headers().firstValue("content-type").orElse("").startsWith("text/plain")) {
                throw new IllegalStateException("unexpected answer " + r.statusCode() + " " + r.body());
            }
            return r.body();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }
}
