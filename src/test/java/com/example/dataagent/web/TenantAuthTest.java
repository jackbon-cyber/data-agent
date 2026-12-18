package com.example.dataagent.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class TenantAuthTest {

    @Test
    void resolvesTenantFromToken() {
        TenantAuth auth = new TenantAuth("acme:token-a,globex:token-b", null);
        Optional<TenantAuth.Identity> identity = auth.authenticate("Bearer token-b");
        assertTrue(identity.isPresent());
        assertEquals("globex", identity.get().tenant());
    }

    @Test
    void unknownTokenIsRejected() {
        TenantAuth auth = new TenantAuth("acme:token-a", null);
        assertTrue(auth.authenticate("Bearer nope").isEmpty());
    }

    @Test
    void missingHeaderIsRejected() {
        TenantAuth auth = new TenantAuth("acme:token-a", null);
        assertTrue(auth.authenticate(null).isEmpty());
        assertTrue(auth.authenticate("Basic x").isEmpty());
    }

    @Test
    void prefixOfTokenIsNotAccepted() {
        // 前缀匹配会让 token 可以被逐字符猜出来。
        TenantAuth auth = new TenantAuth("acme:secret-token", null);
        assertTrue(auth.authenticate("Bearer secret").isEmpty());
    }

    @Test
    void fallsBackToSingleTenantToken() {
        TenantAuth auth = new TenantAuth(null, "dev-token");
        assertEquals("default", auth.authenticate("Bearer dev-token").orElseThrow().tenant());
    }

    @Test
    void malformedSpecFailsFast() {
        assertThrows(IllegalStateException.class, () -> new TenantAuth("broken-entry", null));
    }

    @Test
    void noTokenAtAllRefusesToStart() {
        assertThrows(IllegalStateException.class, () -> new TenantAuth(null, null));
    }

    @Test
    void listsTenants() {
        TenantAuth auth = new TenantAuth("acme:a,globex:b", null);
        assertEquals(2, auth.tenants().size());
    }
}
