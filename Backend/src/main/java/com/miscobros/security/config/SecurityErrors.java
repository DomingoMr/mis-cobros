package com.miscobros.security.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

final class SecurityErrors {
    private SecurityErrors() { }

    static void unauthorized(HttpServletResponse response) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        problem(response, 401, "Unauthorized", "A valid access token is required.");
    }

    static void forbidden(HttpServletResponse response) throws IOException {
        problem(response, 403, "Forbidden", "This operation is not permitted.");
    }

    private static void problem(HttpServletResponse response, int status, String title, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":"
            + status + ",\"detail\":\"" + detail + "\"}");
    }
}
