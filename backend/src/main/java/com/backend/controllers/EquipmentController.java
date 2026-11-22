package com.backend.controllers;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.backend.api.controllers.EquipmentApi;
import com.backend.api.model.AvailabilityResponse;
import com.backend.api.model.BookedPeriod;
import com.backend.api.model.EquipmentConditionRequest;
import com.backend.api.model.EquipmentPage;
import com.backend.api.model.EquipmentRequest;
import com.backend.api.model.EquipmentResponse;
import com.backend.api.model.HistoryEntry;
import com.backend.services.AvailabilityService;
import com.backend.services.EquipmentService;
import com.backend.services.ReservationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@RestController 
public class EquipmentController implements EquipmentApi {

    private final EquipmentService equipmentService;
    private final AvailabilityService availabilityService;
    private final ReservationService reservationService;

    public EquipmentController(EquipmentService equipmentService, AvailabilityService availabilityService,
                               ReservationService reservationService) {
        this.equipmentService = equipmentService;
        this.availabilityService = availabilityService;
        this.reservationService = reservationService;
    }

    @Override
    public ResponseEntity<AvailabilityResponse> checkAvailability(Long id, @NotNull @Valid LocalDate from,
            @NotNull @Valid LocalDate to) {
        return ResponseEntity.ok(availabilityService.checkAvailability(id, from, to));
    }

    @Override
    public ResponseEntity<EquipmentResponse> createEquipment(@Valid EquipmentRequest equipmentRequest) {
        EquipmentResponse response = equipmentService.createEquipment(equipmentRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Override
    public ResponseEntity<Void> deleteEquipment(Long id) {
        equipmentService.deleteEquipment(id);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<List<BookedPeriod>> listBookedPeriods(Long id, @Valid LocalDate from, @Valid LocalDate to) {
        return ResponseEntity.ok(availabilityService.listBookedPeriods(id, from, to));
    }

    @Override
    public ResponseEntity<List<HistoryEntry>> getEquipmentHistory(Long id) {
        return ResponseEntity.ok(reservationService.getEquipmentHistory(id));
    }

    @Override
    public ResponseEntity<EquipmentResponse> getEquipment(Long id) {
        return ResponseEntity.ok(equipmentService.getEquipment(id));
    }

    @Override
    public ResponseEntity<EquipmentPage> listEquipment(@Valid Long categoryId, @Valid Long departmentId,
            @Valid Long hazardClassId, @Valid String q, @Min(0) @Valid Integer page,
            @Min(1) @Max(100) @Valid Integer size) {
        return ResponseEntity.ok(equipmentService.listEquipment(categoryId, departmentId, hazardClassId, q, page, size));
    }

    @Override
    public ResponseEntity<EquipmentResponse> updateEquipmentCondition(Long id,
            @Valid EquipmentConditionRequest equipmentConditionRequest) {
        return ResponseEntity.ok(equipmentService.updateCondition(id, equipmentConditionRequest));
    }

    @Override
    public ResponseEntity<EquipmentResponse> updateEquipment(Long id, @Valid EquipmentRequest equipmentRequest) {
        return ResponseEntity.ok(equipmentService.updateEquipment(id, equipmentRequest));
    }
}
