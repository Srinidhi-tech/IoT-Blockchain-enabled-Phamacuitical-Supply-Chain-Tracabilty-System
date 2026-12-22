package com.pharmatrace;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PharmaTraceApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Dashboard renders with hosted config, Live Temperature tab, and RFID lookup tab")
    void contextLoadsAndIndexRenders() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("index"))
                .andExpect(model().attributeExists("batch", "hubs", "tempMin", "tempMax", "pollIntervalMs"))
                .andExpect(content().string(containsString("Live Temperature")))
                .andExpect(content().string(containsString("RFID Lookup")));
    }

    @Test
    @DisplayName("REST API /api/health and /api/config respond cleanly without local IP")
    void testHealthAndConfig() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.ledgerStatus", notNullValue()));

        mockMvc.perform(get("/api/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pollIntervalMs", is(2000)))
                .andExpect(jsonPath("$.tempMin", is(2.0)))
                .andExpect(jsonPath("$.tempMax", is(8.0)));
    }

    @Test
    @DisplayName("REST API /api/telemetry accepts optional timestamp and returns full breach metadata")
    void testIngestTelemetryTag1() throws Exception {
        String payload = """
                {
                    "rfidUid": "2AF52B07",
                    "batchId": "VAX-B4920-COVID19",
                    "temperature": 4.5,
                    "humidity": 45.0,
                    "locationName": "Distributor Hub (College)",
                    "timestamp": "2026-12-22T17:00:00Z"
                }
                """;

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid", is(true)))
                .andExpect(jsonPath("$.rfidValidity", is("VALID")))
                .andExpect(jsonPath("$.buzzer", is(false)))
                .andExpect(jsonPath("$.led", is("GREEN")))
                .andExpect(jsonPath("$.verificationStatus", is("AUTHENTIC_VERIFIED")))
                .andExpect(jsonPath("$.breachCount", notNullValue()))
                .andExpect(jsonPath("$.totalBreachSeconds", notNullValue()))
                .andExpect(jsonPath("$.activeBreach", notNullValue()))
                .andExpect(jsonPath("$.txHash", startsWith("0x")));
    }

    @Test
    @DisplayName("REST API /api/telemetry triggers buzzer and RED LED on unauthorized tag")
    void testIngestTelemetryUnauthorized() throws Exception {
        String payload = """
                {
                    "rfidUid": "DEADBEEF",
                    "batchId": "VAX-B4920-COVID19",
                    "temperature": 4.5,
                    "humidity": 45.0,
                    "locationName": "Distributor Hub (College)"
                }
                """;

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid", is(false)))
                .andExpect(jsonPath("$.rfidValidity", is("TAMPER")))
                .andExpect(jsonPath("$.buzzer", is(true)))
                .andExpect(jsonPath("$.led", is("RED")))
                .andExpect(jsonPath("$.verificationStatus", is("UNAUTHORIZED_TAG_BREACH")))
                .andExpect(jsonPath("$.txHash", startsWith("0x")));
    }

    @Test
    @DisplayName("GET /api/telemetry/history?limit=60 and GET /api/rfid/{uid}/summary respond cleanly")
    void testHistoryAndRfidSummary() throws Exception {
        mockMvc.perform(get("/api/telemetry/history?limit=60"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", isA(java.util.List.class)));

        mockMvc.perform(get("/api/rfid/2AF52B07/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rfidUid", is("2AF52B07")))
                .andExpect(jsonPath("$.validityStatus", is("VALID")))
                .andExpect(jsonPath("$.valid", is(true)))
                .andExpect(jsonPath("$.breachCount", notNullValue()))
                .andExpect(jsonPath("$.totalBreachSeconds", notNullValue()))
                .andExpect(jsonPath("$.totalBreachFormatted", notNullValue()))
                .andExpect(jsonPath("$.breachIntervals", isA(java.util.List.class)));
    }
}
