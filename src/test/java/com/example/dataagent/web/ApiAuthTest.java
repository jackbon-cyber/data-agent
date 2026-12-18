package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ApiAuthTest {

    @Test
    void correctTokenIsAccepted() {
        assertTrue(new ApiAuth("secret").isAuthorized("Bearer secret"));
    }

    @Test
    void wrongTokenIsRejected() {
        assertFalse(new ApiAuth("secret").isAuthorized("Bearer other"));
    }

    @Test
    void missingHeaderIsRejected() {
        assertFalse(new ApiAuth("secret").isAuthorized(null));
    }

    @Test
    void wrongSchemeIsRejected() {
        assertFalse(new ApiAuth("secret").isAuthorized("Basic secret"));
    }

    @Test
    void emptyTokenRefusesToStart() {
        // 绝不能以「不鉴权」的方式悄悄启动。
        assertThrows(IllegalStateException.class, () -> new ApiAuth(""));
    }
}
