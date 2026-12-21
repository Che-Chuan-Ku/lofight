package net.daywar.account.web;

import org.springframework.http.HttpStatus;

/**
 * Error codes of the account API. Messages are player-facing and never reveal which check failed beyond what the
 * approved design allows (a wrong email and a wrong password look the same).
 */
public enum ErrorCode {
    INVALID_REQUEST("act000", HttpStatus.BAD_REQUEST, "請求格式不正確"),
    INVALID_EMAIL("act001", HttpStatus.BAD_REQUEST, "Email 格式不正確"),
    INVALID_PASSWORD("act002", HttpStatus.BAD_REQUEST, "密碼長度需為 8 到 72 個字元"),
    INVALID_NICKNAME("act003", HttpStatus.BAD_REQUEST, "暱稱需為 1 到 12 個字"),
    EMAIL_TAKEN("act004", HttpStatus.CONFLICT, "這個 Email 已經註冊過"),
    BAD_CREDENTIALS("act005", HttpStatus.UNAUTHORIZED, "Email 或密碼不正確"),
    LOCKED("act006", HttpStatus.LOCKED, "嘗試太多次，請稍後再試"),
    RATE_LIMITED("act007", HttpStatus.TOO_MANY_REQUESTS, "嘗試太多次，請稍後再試"),
    GOOGLE_UNAVAILABLE("act008", HttpStatus.SERVICE_UNAVAILABLE, "目前無法使用 Google 登入"),
    GOOGLE_REJECTED("act009", HttpStatus.UNAUTHORIZED, "Google 登入沒有成功"),
    SESSION_INVALID("act010", HttpStatus.UNAUTHORIZED, "登入已失效，請重新登入"),
    UNAUTHORIZED("act011", HttpStatus.UNAUTHORIZED, "請先登入"),
    FORBIDDEN_ORIGIN("act012", HttpStatus.FORBIDDEN, "請求來源不被允許"),
    ACCOUNT_CONFLICT("act013", HttpStatus.CONFLICT, "這個帳號目前無法用這個方式登入"),
    NOT_FOUND("act014", HttpStatus.NOT_FOUND, "找不到資源"),
    NICKNAME_NOT_ALLOWED("act015", HttpStatus.BAD_REQUEST, "暱稱含有不允許的字詞或字元"),
    SPONSOR_NOT_OPEN("act020", HttpStatus.FORBIDDEN, "贊助尚未開放"),
    SPONSOR_INVALID_PLAN("act021", HttpStatus.BAD_REQUEST, "請選擇贊助方案"),
    SPONSOR_TOO_MANY_OPEN_ORDERS("act022", HttpStatus.TOO_MANY_REQUESTS, "未完成的贊助單過多，請稍後再試"),
    /** DONATE mode (ECPAY_DONATE_URL set): sponsorship goes through the ECPay streamer link, not through orders. */
    SPONSOR_DONATE_MODE("act023", HttpStatus.CONFLICT, "贊助方式已更新，請重新整理頁面"),
    INTERNAL("act099", HttpStatus.INTERNAL_SERVER_ERROR, "系統忙碌中，請稍後再試");

    private final String code;
    private final HttpStatus status;
    private final String message;

    ErrorCode(String code, HttpStatus status, String message) {
        this.code = code;
        this.status = status;
        this.message = message;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
