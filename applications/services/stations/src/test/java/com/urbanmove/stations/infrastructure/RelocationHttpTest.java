package com.urbanmove.stations.infrastructure;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.urbanmove.stations.application.Relocations;
import com.urbanmove.stations.domain.Relocation.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.method.HandlerMethod;

@WebMvcTest(controllers = RelocationHttp.class, properties = {
        "stations.jwt.secret=" + RelocationHttpTest.KEY, "stations.jwt.issuer=test"})
class RelocationHttpTest {
    static final String KEY = "synthetic-station-token-test-only-0123456789";
    private static final UUID ORDER = UUID.randomUUID(), ID = UUID.randomUUID();
    private static final String ROOT = "/api/v1/stations/relocations/" + ORDER;
    private static final String PUT = ROOT + "/intents/" + ID;
    private static final String GET = ROOT + "/evidence/" + ID;
    private static final String SCOPE = "stations.relocation.manage";
    private static final String CLIENT = "fleet_relocation";
    private static final String VALID = token(CLIENT, "service", "stations", SCOPE, 600);

    @Autowired MockMvc mvc;
    @MockBean Relocations service;

    @Test
    void creationReplayAndEvidence() throws Exception {
        var vehicle = UUID.randomUUID();
        var origin = UUID.randomUUID();
        var destination = UUID.randomUUID();
        var intent = new Intent(Action.PREPARE, vehicle, origin, destination, null);
        var now = Instant.now();
        var receipt = new Receipt(ORDER, ID, ID, Action.PREPARE, vehicle, origin, destination,
                origin, 5, 6, true, now, now);
        when(service.apply(ORDER, ID, intent)).thenReturn(new Result(true, receipt), new Result(false, receipt));
        when(service.get(ORDER, ID)).thenReturn(new Evidence(false, receipt));
        String body = """
                {"action":"PREPARE","vehicleId":"%s","originStationId":"%s","destinationStationId":"%s"}
                """.formatted(vehicle, origin, destination);
        for (int statusCode : new int[]{201, 200}) {
            mvc.perform(put(PUT).header("Authorization", VALID).contentType("application/json").content(body))
                    .andExpect(status().is(statusCode)).andExpect(jsonPath("$.evidenceId").value(ID.toString()));
        }
        mvc.perform(get(GET).header("Authorization", VALID)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current").value(false))
                .andExpect(jsonPath("$.receipt.orderId").value(ORDER.toString()));
    }

    @Test
    void invalidCredentialsTakePrecedenceOverMalformedInput() throws Exception {
        for (String credential : new String[]{"Bearer broken", token(CLIENT, "service", "fleet", SCOPE, 30),
                token(CLIENT, "service", "stations", SCOPE, -60)}) {
            mvc.perform(put(PUT).header("Authorization", credential).contentType("application/json").content("{"))
                    .andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate", "Bearer"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        }
        mvc.perform(get(GET)).andExpect(status().isUnauthorized());
        mvc.perform(get(GET).header("Authorization", VALID, VALID)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void requiresAnExpiringTokenExclusivelyIssuedForStations() throws Exception {
        for (String credential : List.of(
                "Basic invalid",
                signed("test", List.of("stations"), SCOPE, null, KEY),
                signed("test", List.of("stations", "fleet"), SCOPE, 60, KEY),
                signed("other", List.of("stations"), SCOPE, 60, KEY),
                signed("test", List.of("stations"), SCOPE, 60, KEY + "-other"))) {
            mvc.perform(get(GET).header("Authorization", credential))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        }
        for (Object scope : new Object[]{null, List.of(SCOPE)}) {
            mvc.perform(get(GET).header("Authorization", signed("test", List.of("stations"), scope, 60, KEY)))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        }
        verifyNoInteractions(service);
    }

    @Test
    void missingVerificationSettingsDenyRelocationsButDoNotBlockUnrelatedHandlers() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", VALID);
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(mock(RelocationHttp.class),
                RelocationHttp.class.getDeclaredMethod("get", String.class, String.class));
        var unrelated = new HandlerMethod(this, getClass().getDeclaredMethod("creationReplayAndEvidence"));
        for (var access : List.of(new RelocationAccess("", "test"), new RelocationAccess(KEY, " "))) {
            assertThatThrownBy(() -> access.preHandle(request, response, handler))
                    .isInstanceOfSatisfying(RelocationAccess.Denied.class, denied -> assertThat(denied.status).isEqualTo(401));
            assertThat(access.preHandle(request, response, unrelated)).isTrue();
            assertThat(access.preHandle(request, response, new Object())).isTrue();
        }
    }

    @Test
    void insufficientGrantsDoNotAuthorizeEitherRoute() throws Exception {
        for (String credential : new String[]{token("fleet", "service", "stations", SCOPE, 60),
                token(CLIENT, "user", "stations", SCOPE, 60),
                token(CLIENT, "service", "stations", SCOPE + ".extra", 60)}) {
            mvc.perform(get(GET).header("Authorization", credential)).andExpect(status().isForbidden());
            mvc.perform(put(PUT).header("Authorization", credential).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedOrExtendedCommands() throws Exception {
        String body = """
                {"action":"PREPARE","vehicleId":"%s","originStationId":"%s","destinationStationId":"%s"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()).trim();
        for (String invalid : new String[]{"", "{", "null", "{}", "{\"action\":1}", body + "{}",
                body.replace("PREPARE", "UNKNOWN"), body.replace("PREPARE", "STOP_DEPARTURE"),
                body.replace("vehicleId", "assetId"), body.replaceFirst("\"vehicleId\":\"[^\"]+\"", "\"vehicleId\":5"),
                body.replaceFirst("\"originStationId\":\"[^\"]+\"", "\"originStationId\":\"not-a-uuid\""),
                body.replace("}", ",\"preparationId\":null}"), body.replace("}", ",\"docked\":true}"),
                body.replace("}", ",\"action\":\"PREPARE\"}")}) {
            mvc.perform(put(PUT).header("Authorization", VALID).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(ROOT + "/evidence/1-1-1-1-1").header("Authorization", VALID))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({"MISSING,404", "CONFLICT,409", "INVALID,422", "UNAVAILABLE,503"})
    void mapsFailuresToProblems(Fault fault, int code) throws Exception {
        when(service.apply(any(), any(), any())).thenThrow(new Failure(fault));
        String body = """
                {"action":"SETTLE_ORIGIN","vehicleId":"%s","originStationId":"%s",
                 "destinationStationId":"%s","preparationId":"%s"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        mvc.perform(put(PUT).header("Authorization", VALID).contentType("application/json").content(body))
                .andExpect(status().is(code)).andExpect(jsonPath("$.status").value(code));
    }

    @Test
    void hidesStorageFailures() throws Exception {
        when(service.get(ORDER, ID)).thenThrow(new DataAccessResourceFailureException("private details"));
        mvc.perform(get(GET).header("Authorization", VALID)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").doesNotExist());
    }

    private static String token(String sub, String type, String audience, String scope, int seconds) {
        return signed("test", List.of(audience), scope, seconds, KEY, sub, type);
    }

    private static String signed(String issuer, List<String> audiences, Object scope, Integer seconds, String key) {
        return signed(issuer, audiences, scope, seconds, key, CLIENT, "service");
    }

    private static String signed(String issuer, List<String> audiences, Object scope, Integer seconds, String key,
                                 String subject, String type) {
        var jwt = Jwts.builder().subject(subject).issuer(issuer).claim("subject_type", type);
        var audience = jwt.audience();
        audiences.forEach(audience::add);
        audience.and();
        if (scope != null) jwt.claim("scope", scope);
        if (seconds != null) jwt.expiration(Date.from(Instant.now().plusSeconds(seconds)));
        return "Bearer " + jwt.signWith(Keys.hmacShaKeyFor(key.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }
}
