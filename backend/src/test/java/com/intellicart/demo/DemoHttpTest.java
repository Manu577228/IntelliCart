package com.intellicart.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "intellicart.mcp.enabled=false")
@AutoConfigureMockMvc
class DemoHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void cartWorkflowRequiresCsrfAndExplicitApprovalAndReplaysIdempotently() throws Exception {
        Client client = open();
        mvc.perform(post("/api/demo/cart/review").session(client.session()).contentType(MediaType.APPLICATION_JSON)
                .content(selection(6700)))
            .andExpect(status().isForbidden());
        send(client, "/cart/review", selection(6699)).andExpect(status().isBadRequest());
        String review = send(client, "/cart/review", selection(6700)).andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("REVIEW_REQUIRED"))
            .andExpect(jsonPath("$.subtotalPaise").value(4200))
            .andExpect(jsonPath("$.deliveryFeePaise").value(2500))
            .andExpect(jsonPath("$.totalPaise").value(6700)).andReturn().getResponse().getContentAsString();
        int version = json.readTree(review).path("version").asInt();
        send(client, "/cart/simulate", simulation(version, "cart-123")).andExpect(status().isConflict());
        send(client, "/cart/approve", "{\"version\":" + version + ",\"accepted\":false}").andExpect(status().isBadRequest());
        send(client, "/cart/approve", "{\"version\":" + version + ",\"accepted\":true}").andExpect(status().isOk());
        var first = send(client, "/cart/simulate", simulation(version, "cart-123")).andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("CONFIRMED")).andReturn().getResponse().getContentAsString();
        send(client, "/cart/simulate", simulation(version, "cart-123")).andExpect(status().isOk())
            .andExpect(content().json(first));
        send(client, "/cart/simulate", simulation(version, "cart-124")).andExpect(status().isConflict());
        mvc.perform(get("/api/demo/analytics").session(client.session()))
            .andExpect(jsonPath("$.confirmedCarts").value(1))
            .andExpect(jsonPath("$.spentPaise").value(95_300));
    }

    @Test
    void changedPantryInvalidatesPendingApprovalAndOtherClientsCannotSeeItsItems() throws Exception {
        Client owner = open();
        Client outsider = open();
        var review = send(owner, "/cart/review", selection(20000)).andExpect(status().isOk()).andReturn();
        int version = json.readTree(review.getResponse().getContentAsString()).path("version").asInt();
        send(owner, "/cart/approve", "{\"version\":" + version + ",\"accepted\":true}").andExpect(status().isOk());
        String added = send(owner, "/pantry", """
            {"name":"Fresh fennel","quantity":250,"unit":"G","lowStockThreshold":50}
            """).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = null;
        for (var item : json.readTree(added)) {
            if (item.path("name").asText().equals("Fresh fennel")) {
                id = item.path("id").asText();
            }
        }
        assertThat(id).isNotBlank();
        send(outsider, "/pantry/" + id + "/adjust", "{\"delta\":1}").andExpect(status().isNotFound());
        mvc.perform(get("/api/demo/cart").session(outsider.session())).andExpect(jsonPath("$.state").value("DRAFT"));
        send(owner, "/cart/simulate", simulation(version, "too-late")).andExpect(status().isConflict());
        mvc.perform(get("/api/demo/cart").session(owner.session())).andExpect(jsonPath("$.state").value("CANCELLED"));
        send(owner, "/reset", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.pantryCount").value(12));
    }

    @Test
    void structuredAssistantCanClarifyAndStreamItsFinalReply() throws Exception {
        Client client = open();
        send(client, "/assistant", "{\"message\":\"Plan meals\"}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.needsClarification").value(true));
        var stream = send(client, "/assistant/stream", """
            {"message":"Plan seven days of meals for two within ₹2,000"}
            """).andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("event:reply")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("MEAL_PLAN")));
        mvc.perform(get("/api/demo/plan").session(client.session()))
            .andExpect(jsonPath("$.meals.length()").value(7))
            .andExpect(jsonPath("$.budgetPaise").value(200_000));
    }

    @Test
    void readinessAndApiScopeAreExplicitAndValidationSurvivesInvalidRequests() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/admin")).andExpect(status().isUnauthorized());
        Client client = open();
        send(client, "/pantry", "{\"name\":\"Rice\",\"quantity\":-1,\"unit\":\"G\"}")
            .andExpect(status().isBadRequest());
        send(client, "/pantry", "{\"name\":\"Rice\",\"quantity\":2,\"unit\":\"G\",\"unexpected\":true}")
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/demo/dashboard").header("Origin", "https://different.example"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mvc.perform(get("/api/demo/session/export").session(client.session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("synthetic-demo"))
            .andExpect(jsonPath("$.movements[0].ingredient").value("rice"));
    }

    private Client open() throws Exception {
        var result = mvc.perform(get("/api/demo/dashboard")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-IntelliCart-Mode", "synthetic-demo"))
            .andExpect(jsonPath("$.mealsPlanned").value(7)).andReturn();
        var token = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(token).isNotNull();
        return new Client((MockHttpSession) result.getRequest().getSession(false), token);
    }

    private ResultActions send(Client client, String path, String body) throws Exception {
        return mvc.perform(post("/api/demo" + path).session(client.session()).cookie(client.token())
            .header("X-XSRF-TOKEN", client.token().getValue()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String simulation(int version, String key) {
        return "{\"version\":" + version + ",\"idempotencyKey\":\"" + key + "\"}";
    }

    private static String selection(int budget) {
        return "{\"budgetPaise\":" + budget + ",\"selections\":[{\"productId\":\"rice-500\",\"quantity\":1}]}";
    }

    private record Client(MockHttpSession session, Cookie token) {}
}
