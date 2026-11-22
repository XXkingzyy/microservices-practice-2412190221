package com.zjgsu.jzy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "app.auth.enabled=true",
    "app.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU=",
    "app.auth.user-password=test-only-user",
    "app.auth.admin-password=test-only-admin"
})
class AuthApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    @Test
    void validCredentialsReturnBearerTokenAndRoleAndStoreOnlyHash() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("""
                    {"username":"demo-user","password":"test-only-user"}
                    """))
            .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.role").value("USER")).andExpect(jsonPath("$.accessToken").isNotEmpty());
        mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("""
                    {"username":"demo-admin","password":"test-only-admin"}
                    """))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        assertThat(jdbc.queryForObject("select password_hash from auth_accounts where username = ?",
            String.class, "demo-user")).startsWith("$2").doesNotContain("test-only-user");
    }

    @Test
    void invalidCredentialsAreRejected() throws Exception {
        MockMvcBuilders.webAppContextSetup(context).build()
            .perform(post("/api/auth/login").contentType("application/json")
                .content("""
                    {"username":"demo-user","password":"incorrect","role":"ADMIN"}
                    """))
            .andExpect(status().isUnauthorized());
    }
}
