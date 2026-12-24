package com.manacommunity.parking.controller;

import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.parking.dto.*;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.parking.security.DeviceKeys;
import com.manacommunity.parking.service.EvChargingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/parking/ev")
@RequiredArgsConstructor
public class EvChargingController {

    private final EvChargingService evChargingService;
    private final DeviceKeys deviceKeys;

    @PostMapping("/telemetry")
    public ResponseEntity<Void> recordTelemetry(
            @RequestHeader(value = "X-EV-API-Key", required = false) String chargerKey,
            @Valid @RequestBody EvTelemetryRequest request) {
        evChargingService.processTelemetry(deviceKeys.chargerCommunity(chargerKey), request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/sessions/start")
    public ResponseEntity<EvChargingSessionResponse> startSession(
            @Valid @RequestBody StartChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(evChargingService.startSession(principal, request));
    }

    @PostMapping("/sessions/{sessionId}/stop")
    public ResponseEntity<EvChargingSessionResponse> stopSession(
            @PathVariable Long sessionId,
            @Valid @RequestBody StopChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.stopSession(sessionId, request, principal));
    }

    @GetMapping("/chargers")
    public ResponseEntity<List<EvChargerResponse>> getChargers(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.getChargers(TenantAccessGuard.ownCommunityId(principal)));
    }

    @GetMapping("/chargers/{chargerId}/live")
    public ResponseEntity<EvLiveTelemetryResponse> getLiveTelemetry(
            @PathVariable Long chargerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.getLiveTelemetry(chargerId, principal));
    }

    @GetMapping("/sessions/my")
    public ResponseEntity<List<EvChargingSessionResponse>> getMySessions(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.getResidentSessions(principal.getId()));
    }
}
