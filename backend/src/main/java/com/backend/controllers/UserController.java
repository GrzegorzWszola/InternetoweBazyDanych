package com.backend.controllers;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.backend.api.controllers.UsersApi;
import com.backend.api.model.ChangeClearanceRequest;
import com.backend.api.model.ChangeRoleRequest;
import com.backend.api.model.HistoryEntry;
import com.backend.api.model.UserPage;
import com.backend.api.model.UserResponse;
import com.backend.services.ReservationService;
import com.backend.services.UserService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@RestController 
public class UserController implements UsersApi {

    private final UserService userService;
    private final ReservationService reservationService;

    public UserController(UserService userService, ReservationService reservationService) {
        this.userService = userService;
        this.reservationService = reservationService;
    }

    @Override
    public ResponseEntity<List<HistoryEntry>> getUserHistory(Long id) {
        return ResponseEntity.ok(reservationService.getUserHistory(id));
    }

    @Override
    public ResponseEntity<UserResponse> changeUserClearance(Long id,
            @Valid ChangeClearanceRequest changeClearanceRequest) {
        return ResponseEntity.ok(userService.changeUserClearance(id, changeClearanceRequest));
    }

    @Override
    public ResponseEntity<UserResponse> changeUserRole(Long id, @Valid ChangeRoleRequest changeRoleRequest) {
        return ResponseEntity.ok(userService.changeUserRole(id, changeRoleRequest));
    }

    @Override
    public ResponseEntity<UserResponse> getUser(Long id) {
        return ResponseEntity.ok(userService.getUserById(id));
    }

    @Override
    public ResponseEntity<UserPage> listUsers(@Min(0) @Valid Integer page, @Min(1) @Max(100) @Valid Integer size) {
        return ResponseEntity.ok(userService.listUsers(page, size));
    }
}
