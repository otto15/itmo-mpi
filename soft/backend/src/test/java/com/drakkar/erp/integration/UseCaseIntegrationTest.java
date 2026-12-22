package com.drakkar.erp.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UseCaseIntegrationTest extends PostgresIntegrationTest {
    private static final long PREPARATION_EXPEDITION = 202L;
    private static final long HALVDAN_ASSIGNMENT = 301L;
    private static final long EINAR = 112L;

    @Test
    void uc1Fr01JarlCreatesExpeditionInPreparationAndHistoryRecordsIt() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");
        int before = count("select count(*) from expedition where settlement_id = 1");

        mockMvc.perform(post("/api/expeditions")
                        .header("Authorization", jarl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Поход в Йорк","target":"Город Йорвик","plannedDeparture":"2027-05-01"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("EXPEDITION_PLANNED"));

        assertThat(count("select count(*) from expedition where settlement_id = 1")).isEqualTo(before + 1);
        Long id = jdbc.queryForObject("select id from expedition where name = 'Поход в Йорк'", Long.class);
        assertThat(jdbc.queryForObject("select status from expedition where id = ?", String.class, id))
                .isEqualTo("PREPARATION");
        assertThat(count("""
                select count(*) from audit_event
                 where aggregate_id = ? and event_type = 'EXPEDITION_PLANNED'
                   and details->>'to' = 'PREPARATION' and details->>'result' = 'APPLIED'
                """, id)).isEqualTo(1);
    }

    @Test
    void uc1Fr01IncompleteExpeditionIsRejectedWithFieldMessages() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");
        int before = count("select count(*) from expedition");

        mockMvc.perform(post("/api/expeditions")
                        .header("Authorization", jarl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"target\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(count("select count(*) from expedition")).isEqualTo(before);
    }

    @Test
    void uc2Fr02Nfr04JarlSummaryShowsCrewShipResourcesRouteAndBlockers() throws Exception {
        mockMvc.perform(get("/api/demo/state").header("Authorization", bearer("ragnar", "raven-2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].crewSize").value(hasItem(notNullValue())))
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].fleet.length()").value(2))
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].preparation.route.length()").value(2))
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].preparation.requirements.length()").value(1))
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].preparation.readiness.ready").value(false))
                .andExpect(jsonPath("$.stock.length()").value(6));
    }

    @Test
    void uc5Fr24Nfr13JarlSearchesHistoryByNameAndStatusWithDates() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");

        mockMvc.perform(get("/api/expeditions").param("status", "COMPLETED").header("Authorization", jarl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].finalizedAt").value(everyItem(notNullValue())))
                .andExpect(jsonPath("$[*].loot.gold").value(everyItem(notNullValue())));

        mockMvc.perform(get("/api/expeditions").param("query", "мэн").header("Authorization", jarl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Поход на остров Мэн"));

        mockMvc.perform(get("/api/expeditions").param("query", "нет такого").header("Authorization", jarl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void uc6Fr09Nfr16JarlAddsWarriorWithCurrentVersionAndStaleVersionIsRejected() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");
        String payload = "{\"userId\":" + EINAR + ",\"expeditionRole\":\"разведчик\",\"expectedVersion\":0}";

        mockMvc.perform(post("/api/expeditions/{id}/crew", PREPARATION_EXPEDITION)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/expeditions/{id}/crew", PREPARATION_EXPEDITION)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_EXPEDITION"));

        assertThat(count("select version from expedition where id = ?", PREPARATION_EXPEDITION)).isEqualTo(1);
        assertThat(count("""
                select count(*) from crew_assignment
                 where expedition_id = ? and user_id = ? and participation_status = 'PENDING'
                """, PREPARATION_EXPEDITION, EINAR)).isEqualTo(1);
    }

    @Test
    void uc6Fr10JarlChangesRoleAndRemovesMemberWithHistory() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");

        mockMvc.perform(post("/api/crew/{id}/role", HALVDAN_ASSIGNMENT)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expeditionRole\":\"кормчий\",\"expectedVersion\":0}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select expedition_role from crew_assignment where id = ?",
                String.class, HALVDAN_ASSIGNMENT)).isEqualTo("кормчий");

        mockMvc.perform(post("/api/crew/{id}/remove", HALVDAN_ASSIGNMENT)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_EXPEDITION"));

        mockMvc.perform(post("/api/crew/{id}/remove", HALVDAN_ASSIGNMENT)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select participation_status from crew_assignment where id = ?",
                String.class, HALVDAN_ASSIGNMENT)).isEqualTo("REMOVED");
        assertThat(count("select version from expedition where id = ?", PREPARATION_EXPEDITION)).isEqualTo(2);
        assertThat(count("""
                select count(*) from audit_event
                 where aggregate_id = ? and event_type in ('CREW_ROLE_CHANGED', 'CREW_MEMBER_REMOVED')
                   and jsonb_exists(details, 'from') and jsonb_exists(details, 'to') and details->>'result' = 'APPLIED'
                """, PREPARATION_EXPEDITION)).isEqualTo(2);

        mockMvc.perform(post("/api/expeditions/{id}/crew", PREPARATION_EXPEDITION)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":104,\"expeditionRole\":\"гребец\",\"expectedVersion\":2}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select participation_status from crew_assignment where id = ?",
                String.class, HALVDAN_ASSIGNMENT)).isEqualTo("PENDING");
    }

    @Test
    void uc6AlternativeFlow1ResidentAlreadyInCrewIsRejected() throws Exception {
        mockMvc.perform(post("/api/expeditions/{id}/crew", PREPARATION_EXPEDITION)
                        .header("Authorization", bearer("ragnar", "raven-2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":104,\"expeditionRole\":\"гребец\",\"expectedVersion\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_CREW"));
    }

    @Test
    void uc8Fr13Fr14NavigatorSavesRouteWithoutTouchingSupplies() throws Exception {
        String navigator = bearer("leif", "route-2026");

        mockMvc.perform(post("/api/expeditions/{id}/preparation", PREPARATION_EXPEDITION)
                        .header("Authorization", navigator).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"route":[{"name":"Каттегат","distanceKm":0},
                                          {"name":"Оркнейские острова","distanceKm":520},
                                          {"name":"Линдисфарн","distanceKm":410}],
                                 "expectedVersion":0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ROUTE_UPDATED"));

        assertThat(count("select count(*) from expedition_route_point where expedition_id = ?", PREPARATION_EXPEDITION))
                .isEqualTo(3);
        assertThat(count("select sum(quantity) from expedition_resource_requirement where expedition_id = ?",
                PREPARATION_EXPEDITION)).isEqualTo(20);
        assertThat(count("""
                select count(*) from audit_event
                 where aggregate_id = ? and event_type = 'ROUTE_UPDATED' and actor_role = 'NAVIGATOR'
                """, PREPARATION_EXPEDITION)).isEqualTo(1);
    }

    @Test
    void uc8NavigatorCannotChangeSuppliesAndInvalidRouteIsRejected() throws Exception {
        String navigator = bearer("leif", "route-2026");

        mockMvc.perform(post("/api/expeditions/{id}/preparation", PREPARATION_EXPEDITION)
                        .header("Authorization", navigator).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"route":[{"name":"Каттегат","distanceKm":0},{"name":"Линдисфарн","distanceKm":900}],
                                 "resources":[{"resource":"PROVISIONS","quantity":5}],"expectedVersion":0}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_FORBIDDEN"));

        mockMvc.perform(post("/api/expeditions/{id}/preparation", PREPARATION_EXPEDITION)
                        .header("Authorization", navigator).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"route":[{"name":"Каттегат","distanceKm":10},{"name":"Линдисфарн","distanceKm":900}],
                                 "expectedVersion":0}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ROUTE"));

        assertThat(count("select version from expedition where id = ?", PREPARATION_EXPEDITION)).isZero();
    }

    @Test
    void uc8NavigatorViewContainsExpeditionsAndRouteOnly() throws Exception {
        mockMvc.perform(get("/api/demo/state").header("Authorization", bearer("leif", "route-2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expeditions.length()").value(7))
                .andExpect(jsonPath("$.expeditions[?(@.id == 202)].preparation.route.length()").value(2))
                .andExpect(jsonPath("$.stock").isEmpty())
                .andExpect(jsonPath("$.crew").isEmpty())
                .andExpect(jsonPath("$.ships").isEmpty())
                .andExpect(jsonPath("$.allocations").isEmpty());
    }

    @Test
    void uc9Fr05Fr06VillagerUpdatesStockWithVersionAndHistory() throws Exception {
        String villager = bearer("gudrun", "storehouse-2026");
        int version = count("select version from warehouse_stock where settlement_id = 1 and resource = 'WOOD'");

        mockMvc.perform(post("/api/stock/{resource}", "WOOD")
                        .header("Authorization", villager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":150,\"expectedVersion\":" + version + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("STOCK_UPDATED"));
        mockMvc.perform(post("/api/stock/{resource}", "WOOD")
                        .header("Authorization", villager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":10,\"expectedVersion\":" + version + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_STOCK"));

        assertThat(count("select quantity from warehouse_stock where settlement_id = 1 and resource = 'WOOD'"))
                .isEqualTo(150);
        assertThat(count("""
                select count(*) from audit_event
                 where settlement_id = 1 and event_type = 'STOCK_UPDATED' and actor_role = 'VILLAGER'
                   and details->>'from' = '120' and details->>'to' = '150'
                """)).isEqualTo(1);
    }

    @Test
    void uc9NewResourceIsAddedAndInvalidQuantitiesAreRejected() throws Exception {
        String villager = bearer("gudrun", "storehouse-2026");

        mockMvc.perform(post("/api/stock/{resource}", "IRON")
                        .header("Authorization", villager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":12}"))
                .andExpect(status().isOk());
        assertThat(count("select quantity from warehouse_stock where settlement_id = 1 and resource = 'IRON'"))
                .isEqualTo(12);

        mockMvc.perform(post("/api/stock/{resource}", "WOOD")
                        .header("Authorization", villager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":-1,\"expectedVersion\":0}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/stock/{resource}", "wood bad")
                        .header("Authorization", villager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESOURCE"));
    }

    @Test
    void uc9QuantityBelowActiveReservationIsRejected() throws Exception {
        String jarl = bearer("ragnar", "raven-2026");
        mockMvc.perform(post("/api/expeditions/{id}/reservations", 207L)
                        .header("Authorization", jarl).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0}"))
                .andExpect(status().isOk());
        int version = count("select version from warehouse_stock where settlement_id = 1 and resource = 'PROVISIONS'");

        mockMvc.perform(post("/api/stock/{resource}", "PROVISIONS")
                        .header("Authorization", bearer("gudrun", "storehouse-2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5,\"expectedVersion\":" + version + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STOCK_BELOW_RESERVED"));
        assertThat(count("select quantity from warehouse_stock where settlement_id = 1 and resource = 'PROVISIONS'"))
                .isEqualTo(90);
    }

    @Test
    void uc9VillagerViewContainsStockOnly() throws Exception {
        mockMvc.perform(get("/api/demo/state").header("Authorization", bearer("gudrun", "storehouse-2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock.length()").value(6))
                .andExpect(jsonPath("$.expeditions").isEmpty())
                .andExpect(jsonPath("$.crew").isEmpty())
                .andExpect(jsonPath("$.ships").isEmpty());
    }

    @Test
    void uc3Sad84UnknownExpeditionIsNotFoundNotConflict() throws Exception {
        mockMvc.perform(post("/api/expeditions/{id}/start", 999_999L)
                        .header("Authorization", bearer("ragnar", "raven-2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0}"))
                .andExpect(status().isNotFound());
    }
}
