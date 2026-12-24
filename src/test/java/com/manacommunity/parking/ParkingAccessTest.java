package com.manacommunity.parking;

import com.jayway.jsonpath.JsonPath;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.model.RolePermission;
import com.manacommunity.common.security.JwtTokenProvider;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.parking.enums.ChargerStatus;
import com.manacommunity.parking.enums.PassStatus;
import com.manacommunity.parking.enums.SlotStatus;
import com.manacommunity.parking.enums.VehicleType;
import com.manacommunity.parking.enums.ViolationStatus;
import com.manacommunity.parking.enums.ViolationType;
import com.manacommunity.parking.model.AnprGateEvent;
import com.manacommunity.parking.model.EvCharger;
import com.manacommunity.parking.model.EvChargingSession;
import com.manacommunity.parking.model.ParkingSlot;
import com.manacommunity.parking.model.ParkingViolation;
import com.manacommunity.parking.model.ParkingVisitorPass;
import com.manacommunity.parking.model.ResidentVehicle;
import com.manacommunity.parking.repository.AnprGateEventRepository;
import com.manacommunity.parking.repository.EvTelemetryHeartbeatRepository;
import com.manacommunity.parking.security.DeviceKeys;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sends real JWTs and device keys through the real security chain. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ParkingAccessTest {

    private static final String SLOTS = "/api/parking/slots", VIOLATIONS = "/api/parking/violations",
            PASSES = "/api/parking/visitor-passes", EV = "/api/parking/ev", GATE = "/api/parking/anpr/webhook";
    private static final String OWN_KEY = "own-society-device-key-0123456789", OTHER_KEY = "other-society-device-key-0123456789";

    /** Device keys name society ids, which only exist once each test has created its societies. */
    @TestConfiguration
    static class Keys {
        static Long own, other;

        @Bean
        @Primary
        DeviceKeys testKeys() {
            return new DeviceKeys("", "") {
                @Override public Long gateCommunity(String key) { return real().gateCommunity(key); }
                @Override public Long chargerCommunity(String key) { return real().chargerCommunity(key); }
            };
        }

        private static DeviceKeys real() {
            String keys = own + ":" + OWN_KEY + "," + other + ":" + OTHER_KEY;
            return new DeviceKeys(keys, keys);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired AnprGateEventRepository events;
    @Autowired EvTelemetryHeartbeatRepository heartbeats;
    @Autowired EntityManager em;

    private Community own, other;
    private AppUser resident, neighbour, manager, parkingLead, guard, outsider, outsideAdmin, platformAdmin;

    @BeforeEach
    void people() {
        own = save(Community.builder().type("APARTMENT").active(true).name("Own").build());
        other = save(Community.builder().type("APARTMENT").active(true).name("Other").build());
        Keys.own = own.getId();
        Keys.other = other.getId();
        resident = user("resident", "MEMBER", own);
        neighbour = user("neighbour", "MEMBER", own);
        manager = user("manager", "FACILITY_MANAGER", own);
        parkingLead = user("lead", "PARKING_LEAD", own);
        guard = user("guard", "SECURITY", own);
        outsider = user("outsider", "MEMBER", other);
        outsideAdmin = user("outside-admin", "ADMIN", other);
        platformAdmin = user("platform", "SUPER_ADMIN", null);
        save(RolePermission.builder().user(parkingLead).role("PARKING_LEAD").permissionKey("Manage Parking").build());
    }

    // ── login ──────────────────────────────────────────────────────────────

    @Test
    void onlyAccessTokensAreAccepted() throws Exception {
        for (String path : new String[] {SLOTS, VIOLATIONS, PASSES + "/my", EV + "/chargers", EV + "/sessions/my"}) {
            call(GET, path, null, null, 401);
        }
        mvc.perform(request(GET, SLOTS).header("Authorization", "Bearer " + tokens.generateRefreshToken(resident)))
                .andExpect(status().is(401));
        call(GET, "/actuator/metrics", null, null, 401);
        call(GET, "/actuator/metrics", manager, null, 403);
        call(GET, "/actuator/health", null, null, 200);
    }

    // ── slots ──────────────────────────────────────────────────────────────

    @Test
    void onlyParkingManagersOfTheSocietyChangeSlots() throws Exception {
        String slot = "{\"slotNumber\":\"A-1\"}";
        call(POST, SLOTS, resident, slot, 403);
        call(POST, SLOTS, guard, slot, 403);
        call(POST, SLOTS, manager, "{\"slotNumber\":\"A-1\",\"communityId\":" + other.getId() + "}", 403);
        call(POST, SLOTS, manager, slot, 201).andExpect(jsonPath("$.communityId").value(own.getId()));
        call(POST, SLOTS, platformAdmin, "{\"slotNumber\":\"Z-1\",\"communityId\":" + other.getId() + "}", 201)
                .andExpect(jsonPath("$.communityId").value(other.getId()));

        call(POST, SLOTS + "/allocate", resident, allocate(resident), 403);
        call(POST, SLOTS + "/allocate", manager, allocate(outsider), 404);
        Number id = idOf(call(POST, SLOTS + "/allocate", parkingLead, allocate(resident), 200)
                .andExpect(jsonPath("$.allocatedFlatNumber").value("flat-resident"))
                .andExpect(jsonPath("$.currentVehiclePlate").value("KA01AB1234")));

        call(POST, SLOTS + "/" + id + "/release", resident, null, 403);
        call(POST, SLOTS + "/" + id + "/release", outsideAdmin, null, 404);
        assertThat(em.find(ParkingSlot.class, id.longValue()).getStatus()).isEqualTo(SlotStatus.OCCUPIED);
        call(POST, SLOTS + "/" + id + "/release", manager, null, 200).andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void allocatingLinksOnlyTheResidentsOwnVehicle() throws Exception {
        save(ParkingSlot.builder().communityId(own.getId()).slotNumber("A-1").build());
        ResidentVehicle neighbours = vehicle(neighbour, "KA01AB1234");
        call(POST, SLOTS + "/allocate", manager, allocate(resident), 200);
        assertThat(neighbours.getAllocatedSlotId()).isNull();
    }

    @Test
    void residentsDoNotSeeWhoHoldsANeighboursSlot() throws Exception {
        ParkingSlot slot = save(ParkingSlot.builder().communityId(own.getId()).slotNumber("A-1").status(SlotStatus.OCCUPIED)
                .allocatedResidentId(neighbour.getId()).allocatedFlatNumber("B-9").currentVehiclePlate("KA05ZZ1").build());
        String path = SLOTS + "/" + slot.getId();
        for (String url : new String[] {path, SLOTS}) {
            String at = url.equals(SLOTS) ? "$[0]" : "$";
            call(GET, url, resident, null, 200).andExpect(jsonPath(at + ".status").value("OCCUPIED"))
                    .andExpect(jsonPath(at + ".allocatedResidentId").isEmpty())
                    .andExpect(jsonPath(at + ".allocatedFlatNumber").isEmpty())
                    .andExpect(jsonPath(at + ".currentVehiclePlate").isEmpty());
            for (AppUser allowed : new AppUser[] {neighbour, guard, manager, parkingLead}) {
                call(GET, url, allowed, null, 200).andExpect(jsonPath(at + ".currentVehiclePlate").value("KA05ZZ1"));
            }
        }
        call(GET, path, outsider, null, 404);
        call(GET, SLOTS, outsideAdmin, null, 200).andExpect(jsonPath("$", hasSize(0)));
        call(GET, SLOTS, platformAdmin, null, 403);
    }

    // ── violations ─────────────────────────────────────────────────────────

    @Test
    void residentsCannotSettleViolations() throws Exception {
        ParkingViolation fine = violation(own, "KA01AB1234", ViolationStatus.REPORTED);
        String path = VIOLATIONS + "/" + fine.getId() + "/status?status=DISMISSED";
        call(PATCH, path, resident, null, 403);
        call(PATCH, path, guard, null, 403);
        call(PATCH, path, outsideAdmin, null, 404);
        assertThat(fine.getStatus()).isEqualTo(ViolationStatus.REPORTED);
        call(PATCH, path, manager, null, 200).andExpect(jsonPath("$.status").value("DISMISSED"));
    }

    @Test
    void residentsSeeReportsTheyMadeOrThatConcernTheirVehicles() throws Exception {
        vehicle(resident, "KA01AB1234");
        call(GET, VIOLATIONS, resident, null, 200).andExpect(jsonPath("$", hasSize(0)));
        call(POST, VIOLATIONS, neighbour, report("ka-01 ab 1234", null), 201)
                .andExpect(jsonPath("$.licensePlate").value("KA01AB1234"));
        call(POST, VIOLATIONS, manager, report("KA99XX1", null), 201);
        violation(other, "KA01AB1234", ViolationStatus.FINED);

        call(GET, VIOLATIONS, resident, null, 200).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].licensePlate").value("KA01AB1234"))
                .andExpect(jsonPath("$[0].reportedByUserId").isEmpty());
        call(GET, VIOLATIONS, neighbour, null, 200).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].reportedByUserId").value(neighbour.getId()));
        call(GET, VIOLATIONS, parkingLead, null, 200).andExpect(jsonPath("$", hasSize(2)));
        call(GET, VIOLATIONS, guard, null, 200).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[1].reportedByUserId").value(neighbour.getId()));
    }

    @Test
    void onlyUpheldReportsInTheSameSocietyRaiseTheFine() throws Exception {
        violation(other, "KA01AB1234", ViolationStatus.FINED);
        violation(own, "KA01AB1234", ViolationStatus.REPORTED);
        violation(own, "KA01AB1234", ViolationStatus.DISMISSED);
        call(POST, VIOLATIONS, neighbour, report("KA01AB1234", null), 201).andExpect(jsonPath("$.fineAmount").value(300.0));
        violation(own, "KA01AB1234", ViolationStatus.PAID);
        call(POST, VIOLATIONS, neighbour, report("KA01AB1234", null), 201).andExpect(jsonPath("$.fineAmount").value(450.0));

        ParkingSlot theirs = save(ParkingSlot.builder().communityId(other.getId()).slotNumber("X").build());
        call(POST, VIOLATIONS, neighbour, report("KA01AB1234", theirs.getId()), 404);
        call(POST, VIOLATIONS, neighbour, report("--", null), 400);
    }

    // ── visitor passes and the gate ────────────────────────────────────────

    @Test
    void aPassOpensOnlyItsOwnSocietysGate() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        call(POST, PASSES, resident, pass("KA 05-mn 77", now.minusHours(1), now.plusHours(1), "Penthouse"), 201)
                .andExpect(jsonPath("$.hostResidentId").value(resident.getId()))
                .andExpect(jsonPath("$.hostFlatNumber").value("flat-resident"));
        call(POST, PASSES, guard, pass("KA05MN78", now.minusHours(1), now.plusHours(1), "B-9"), 201)
                .andExpect(jsonPath("$.hostFlatNumber").value("B-9"));
        call(GET, PASSES + "/my", resident, null, 200).andExpect(jsonPath("$", hasSize(1)));
        call(GET, PASSES + "/my", neighbour, null, 200).andExpect(jsonPath("$", hasSize(0)));
        call(POST, PASSES, resident, pass("KA1", now.plusHours(2), now.plusHours(1), null), 400);
        call(POST, PASSES, resident, pass("KA1", now.minusHours(2), now.minusHours(1), null), 400);
        call(POST, PASSES, resident, pass("??", now, now.plusHours(1), null), 400);

        gate(OWN_KEY, "KA05MN77", 200).andExpect(jsonPath("$.openBarrier").value(true))
                .andExpect(jsonPath("$.matchType").value("VISITOR"));
        gate(OTHER_KEY, "KA05MN77", 200).andExpect(jsonPath("$.openBarrier").value(false));
    }

    @Test
    void theGateOnlyListensToKnownCameras() throws Exception {
        vehicle(resident, "KA01AB1234");
        for (String key : new String[] {null, "", "guess"}) gate(key, "KA01AB1234", 401);
        assertThat(events.count()).isZero();

        // The key decides the society, whatever the request claims.
        device(GATE + "?communityId=" + own.getId(), "X-ANPR-API-Key", OTHER_KEY, capture("KA01AB1234", null), 200)
                .andExpect(jsonPath("$.openBarrier").value(false));
        gate(OWN_KEY, "KA 01 AB 1234", 200).andExpect(jsonPath("$.openBarrier").value(true));
        assertThat(events.findAll()).extracting(AnprGateEvent::getCommunityId)
                .containsExactly(other.getId(), own.getId());
    }

    @Test
    void theGateStaysShutForRemovedVehiclesExpiredPassesAndUnreadablePlates() throws Exception {
        vehicle(resident, "KA01AB1234").setActive(false);
        LocalDateTime yesterday = LocalDateTime.now().minusDays(1);
        save(ParkingVisitorPass.builder().passToken("PASS-OLD").communityId(own.getId()).hostResidentId(resident.getId())
                .visitorName("V").visitorVehiclePlate("KA05MN77").validFrom(yesterday.minusHours(1))
                .validUntil(yesterday.plusHours(1)).status(PassStatus.ACTIVE).build());
        save(ResidentVehicle.builder().communityId(own.getId()).residentId(resident.getId()).licensePlate("")
                .vehicleType(VehicleType.FOUR_WHEELER_SEDAN).build());

        gate(OWN_KEY, "KA01AB1234", 200).andExpect(jsonPath("$.openBarrier").value(false));
        gate(OWN_KEY, "---", 200).andExpect(jsonPath("$.openBarrier").value(false));
        device(GATE, "X-ANPR-API-Key", OWN_KEY, capture("KA05MN77", yesterday), 200)
                .andExpect(jsonPath("$.openBarrier").value(false));
    }

    // ── EV charging ────────────────────────────────────────────────────────

    @Test
    void chargersStayInsideTheirSociety() throws Exception {
        EvCharger theirs = charger(other, "EV-OTHER", 10.0);
        call(POST, EV + "/sessions/start", resident, start(theirs, null), 404);
        call(GET, EV + "/chargers/" + theirs.getId() + "/live", resident, null, 404);
        call(GET, EV + "/chargers/" + theirs.getId() + "/live", outsider, null, 200);
        call(GET, EV + "/chargers", resident, null, 200).andExpect(jsonPath("$", hasSize(0)));

        EvCharger ours = charger(own, "EV-OWN", 100.0);
        call(POST, EV + "/sessions/start", resident, start(ours, vehicle(neighbour, "KA7").getId()), 404);
        call(POST, EV + "/sessions/start", resident, start(charger(own, "EV-SILENT", null), null), 409);
        call(POST, EV + "/sessions/start", resident, start(ours, vehicle(resident, "KA8").getId()), 201);
    }

    @Test
    void onlyTheResidentOrAManagerStopsASessionAndTheMeterSetsTheBill() throws Exception {
        EvCharger charger = charger(own, "EV-OWN", 100.0);
        Number id = idOf(call(POST, EV + "/sessions/start", resident,
                "{\"chargerId\":" + charger.getId() + ",\"currentMeterReading\":500}", 201)
                .andExpect(jsonPath("$.startMeterKwh").value(100.0)));
        telemetry(OWN_KEY, "EV-OWN", 110.0, 200);

        String path = EV + "/sessions/" + id + "/stop", claim = "{\"finalMeterReading\":100}";
        call(POST, path, neighbour, claim, 404);
        call(POST, path, guard, claim, 404);
        call(POST, path, outsideAdmin, claim, 404);
        assertThat(em.find(EvChargingSession.class, id.longValue()).getStatus()).isEqualTo("ACTIVE");
        call(POST, path, resident, claim, 200)
                .andExpect(jsonPath("$.totalKwh").value(10.0)).andExpect(jsonPath("$.totalCost").value(85.0));

        Number second = idOf(call(POST, EV + "/sessions/start", resident, start(charger, null), 201));
        call(POST, EV + "/sessions/" + second + "/stop", manager, claim, 200);
        call(GET, EV + "/sessions/my", resident, null, 200).andExpect(jsonPath("$", hasSize(2)));
        call(GET, EV + "/sessions/my", neighbour, null, 200).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void onlyTheSocietysChargersReportReadings() throws Exception {
        EvCharger charger = charger(own, "EV-OWN", 100.0);
        telemetry(null, "EV-OWN", 1.0, 401);
        telemetry("guess", "EV-OWN", 1.0, 401);
        telemetry(OTHER_KEY, "EV-OWN", 1.0, 404);
        assertThat(charger.getLatestMeterKwh()).isEqualTo(100.0);
        assertThat(heartbeats.count()).isZero();
        telemetry(OWN_KEY, "EV-OWN", 101.0, 200);
        assertThat(charger.getLatestMeterKwh()).isEqualTo(101.0);
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private ResultActions call(HttpMethod method, String path, AppUser caller, String body, int expected) throws Exception {
        MockHttpServletRequestBuilder request = request(method, path);
        if (caller != null) request.header("Authorization", "Bearer " + tokens.generateToken(caller));
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request).andExpect(status().is(expected));
    }

    private ResultActions device(String path, String header, String key, String body, int expected) throws Exception {
        MockHttpServletRequestBuilder request = request(POST, path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header(header, key);
        return mvc.perform(request).andExpect(status().is(expected));
    }

    private ResultActions gate(String key, String plate, int expected) throws Exception {
        return device(GATE, "X-ANPR-API-Key", key, capture(plate, null), expected);
    }

    private void telemetry(String key, String deviceId, double meter, int expected) throws Exception {
        device(EV + "/telemetry", "X-EV-API-Key", key,
                "{\"deviceId\":\"" + deviceId + "\",\"meterReadingKwh\":" + meter + "}", expected);
    }

    private static String capture(String plate, LocalDateTime at) {
        return "{\"gateId\":\"G1\",\"rawLicensePlate\":\"" + plate + "\",\"eventType\":\"ENTRY\",\"confidence\":0.95"
                + (at == null ? "" : ",\"timestamp\":\"" + at + "\"") + "}";
    }

    private static String allocate(AppUser to) {
        return "{\"residentId\":" + to.getId() + ",\"licensePlate\":\"KA 01 AB 1234\",\"vehicleType\":\"FOUR_WHEELER_SEDAN\"}";
    }

    private static String report(String plate, Long slotId) {
        return "{\"licensePlate\":\"" + plate + "\",\"violationType\":\"WRONG_SLOT\",\"slotId\":" + slotId + "}";
    }

    private static String pass(String plate, LocalDateTime from, LocalDateTime until, String flat) {
        return "{\"visitorName\":\"V\",\"visitorVehiclePlate\":\"" + plate + "\",\"validFrom\":\"" + from
                + "\",\"validUntil\":\"" + until + "\"" + (flat == null ? "" : ",\"hostFlatNumber\":\"" + flat + "\"") + "}";
    }

    private static String start(EvCharger charger, Long vehicleId) {
        return "{\"chargerId\":" + charger.getId() + ",\"vehicleId\":" + vehicleId + "}";
    }

    private static Number idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResidentVehicle vehicle(AppUser owner, String plate) {
        return save(ResidentVehicle.builder().communityId(owner.getCommunity().getId()).residentId(owner.getId())
                .licensePlate(plate).vehicleType(VehicleType.FOUR_WHEELER_SEDAN).build());
    }

    private ParkingViolation violation(Community in, String plate, ViolationStatus status) {
        return save(ParkingViolation.builder().communityId(in.getId()).licensePlate(plate)
                .violationType(ViolationType.WRONG_SLOT).status(status).build());
    }

    private EvCharger charger(Community in, String deviceId, Double meter) {
        return save(EvCharger.builder().communityId(in.getId()).deviceId(deviceId)
                .status(ChargerStatus.AVAILABLE).latestMeterKwh(meter).build());
    }

    private AppUser user(String name, String role, Community community) {
        return save(AppUser.builder().email(name + "@example.test").fullName(name).role(role).phone(name)
                .passwordHash("x").dateOfBirth(LocalDate.of(1990, 1, 1)).gender("OTHER").flatNo("flat-" + name)
                .community(community).build());
    }

    private <T> T save(T entity) {
        em.persist(entity);
        em.flush();
        return entity;
    }
}
