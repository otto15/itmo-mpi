package com.drakkar.erp.integration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class AccessMatrixIntegrationTest extends PostgresIntegrationTest {
    private static final Map<String, String[]> ACCOUNTS = Map.of(
            "JARL", new String[]{"ragnar", "raven-2026"},
            "NAVIGATOR", new String[]{"leif", "route-2026"},
            "SHIPBUILDER", new String[]{"floki", "oak-2026"},
            "PRIEST", new String[]{"godi", "blot-2026"},
            "WARRIOR", new String[]{"halvdan", "shield-2026"},
            "VILLAGER", new String[]{"gudrun", "storehouse-2026"});

    private record Operation(String name, HttpMethod method, String path, String body, Set<String> allowed) {
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Arguments> matrix() {
        Set<String> all = ACCOUNTS.keySet();
        Set<String> jarl = Set.of("JARL");
        String route = "{\"route\":[{\"name\":\"Каттегат\",\"distanceKm\":0},{\"name\":\"Линдисфарн\",\"distanceKm\":900}],"
                + "\"expectedVersion\":0}";
        String loot = "{\"loot\":{\"gold\":10,\"provisions\":5,\"thralls\":0},\"fallenAssignmentIds\":[],\"expectedVersion\":0}";
        Stream<Operation> operations = Stream.of(
                new Operation("UC2 state", HttpMethod.GET, "/api/demo/state", null, all),
                new Operation("UC1 create", HttpMethod.POST, "/api/expeditions",
                        "{\"name\":\"Поход\",\"target\":\"Цель\",\"plannedDeparture\":\"2027-05-01\"}", jarl),
                new Operation("UC5 search", HttpMethod.GET, "/api/expeditions?status=COMPLETED", null, jarl),
                new Operation("UC6 add crew", HttpMethod.POST, "/api/expeditions/202/crew",
                        "{\"userId\":112,\"expeditionRole\":\"разведчик\",\"expectedVersion\":0}", jarl),
                new Operation("UC6 change role", HttpMethod.POST, "/api/crew/301/role",
                        "{\"expeditionRole\":\"кормчий\",\"expectedVersion\":0}", jarl),
                new Operation("UC6 remove", HttpMethod.POST, "/api/crew/301/remove", "{\"expectedVersion\":0}", jarl),
                new Operation("UC7 decision", HttpMethod.POST, "/api/crew/301/decision",
                        "{\"decision\":\"CONFIRMED\",\"expectedVersion\":0}", Set.of("WARRIOR")),
                new Operation("UC8 route", HttpMethod.POST, "/api/expeditions/202/preparation", route,
                        Set.of("JARL", "NAVIGATOR")),
                new Operation("UC9 stock", HttpMethod.POST, "/api/stock/WOOD", "{\"quantity\":120,\"expectedVersion\":0}",
                        Set.of("JARL", "VILLAGER")),
                new Operation("UC10 reserve", HttpMethod.POST, "/api/expeditions/207/reservations",
                        "{\"expectedVersion\":0}", jarl),
                new Operation("fleet add", HttpMethod.POST, "/api/expeditions/202/ships", "{\"shipId\":402}", jarl),
                new Operation("fleet remove", HttpMethod.DELETE, "/api/expeditions/202/ships/401", null, jarl),
                new Operation("fleet order ship", HttpMethod.POST, "/api/expeditions/208/ship-requests",
                        "{\"shipName\":\"Скат\",\"shipTypeCode\":\"KNOERR\"}", jarl),
                new Operation("UC3 start", HttpMethod.POST, "/api/expeditions/207/start", "{\"expectedVersion\":0}", jarl),
                new Operation("UC4 preview", HttpMethod.POST, "/api/expeditions/201/finalization-preview", loot, jarl),
                new Operation("UC4 finalize", HttpMethod.POST, "/api/expeditions/201/finalize", loot, jarl),
                new Operation("UC11 stage", HttpMethod.POST, "/api/ships/401/complete-stage", "{\"expectedVersion\":0}",
                        Set.of("SHIPBUILDER")),
                new Operation("UC12 blot", HttpMethod.POST, "/api/ships/401/bless", null, Set.of("PRIEST")),
                new Operation("demo reset", HttpMethod.POST, "/api/demo/reset", null, jarl));
        return operations.flatMap(operation -> ACCOUNTS.keySet().stream()
                .sorted()
                .map(role -> Arguments.of(operation, role)));
    }

    @ParameterizedTest(name = "{0} as {1}")
    @MethodSource("matrix")
    void nfr02EveryOperationIsAllowedOnlyForItsRoles(Operation operation, String role) throws Exception {
        String[] account = ACCOUNTS.get(role);
        MockHttpServletRequestBuilder call = request(operation.method(), operation.path())
                .header("Authorization", bearer(account[0], account[1]));
        if (operation.body() != null) {
            call.contentType(MediaType.APPLICATION_JSON).content(operation.body());
        }
        int auditBefore = count("select count(*) from audit_event");

        MvcResult result = mockMvc.perform(call).andReturn();

        int status = result.getResponse().getStatus();
        if (operation.allowed().contains(role)) {
            assertThat(status).as(operation + " as " + role).isNotIn(401, 403);
        } else {
            assertThat(status).as(operation + " as " + role).isEqualTo(403);
            assertThat(result.getResponse().getContentAsString()).contains("ROLE_FORBIDDEN");
            assertThat(count("select count(*) from audit_event")).isEqualTo(auditBefore);
        }
    }
}
