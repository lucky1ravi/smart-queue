package com.smartqueue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.seed-demo=false", "app.ml.enabled=false", "spring.datasource.url=jdbc:h2:mem:sectest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class SecurityTest {
    @Autowired MockMvc mvc;

    String json(String email, String pw) { return "{\"email\":\"" + email + "\",\"password\":\"" + pw + "\"}"; }

    @Test void rolesAreEnforced() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Cu\",\"email\":\"cu@t.com\",\"password\":\"secret1\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.token").exists());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("cu@t.com", "secret1")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = new com.fasterxml.jackson.databind.ObjectMapper().readTree(res).get("token").asText();

        mvc.perform(get("/api/customer/tokens/active")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/customer/tokens/active").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/staff").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/staff/counter").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/customer/tokens/active").header("Authorization", "Bearer garbage")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/organizations")).andExpect(status().isOk());
    }

    @Test void badLoginAndValidation() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("nobody@t.com", "x"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\",\"email\":\"not-an-email\",\"password\":\"123\"}")).andExpect(status().isBadRequest());
    }

    @Test void organizationRegistrationCreatesAdmin() throws Exception {
        mvc.perform(post("/api/auth/register-organization").contentType(MediaType.APPLICATION_JSON)
                .content("{\"organizationName\":\"Reg Org\",\"type\":\"Bank\",\"adminName\":\"Boss\",\"email\":\"boss@reg.com\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ADMIN")).andExpect(jsonPath("$.user.orgName").value("Reg Org"));
        mvc.perform(post("/api/auth/register-organization").contentType(MediaType.APPLICATION_JSON)
                .content("{\"organizationName\":\"reg org\",\"adminName\":\"B\",\"email\":\"b2@reg.com\",\"password\":\"secret1\"}")).andExpect(status().isConflict());
    }
}
