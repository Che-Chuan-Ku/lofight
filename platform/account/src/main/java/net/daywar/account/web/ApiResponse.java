package net.daywar.account.web;

import java.util.Map;

/** Response envelope, same shape as the DAYWAR ver.S API (status / code / message / data). */
public record ApiResponse<T>(String status, String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("success", "200000", "成功", data);
    }

    public static <T> ApiResponse<T> created(T data) {
        return new ApiResponse<>("success", "201000", "成功", data);
    }

    public static ApiResponse<Map<String, Object>> error(ErrorCode code) {
        return new ApiResponse<>("error", code.code(), code.message(), Map.of());
    }
}
