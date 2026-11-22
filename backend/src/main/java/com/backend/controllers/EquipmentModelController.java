package com.backend.controllers;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.backend.api.controllers.EquipmentModelsApi;
import com.backend.api.model.EquipmentItemRequest;
import com.backend.api.model.EquipmentModelResponse;
import com.backend.api.model.EquipmentResponse;
import com.backend.services.EquipmentService;

import jakarta.validation.Valid;

@RestController
public class EquipmentModelController implements EquipmentModelsApi {

    private final EquipmentService equipmentService;

    public EquipmentModelController(EquipmentService equipmentService) {
        this.equipmentService = equipmentService;
    }

    @Override
    public ResponseEntity<List<EquipmentModelResponse>> listEquipmentModels() {
        return ResponseEntity.ok(equipmentService.listModels());
    }

    @Override
    public ResponseEntity<EquipmentResponse> createEquipmentItem(@Valid EquipmentItemRequest equipmentItemRequest) {
        EquipmentResponse response = equipmentService.createItem(equipmentItemRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
