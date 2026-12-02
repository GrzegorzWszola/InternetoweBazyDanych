package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import com.backend.api.model.CreateReservationRequest;
import com.backend.api.model.IssueEquipmentRequest;
import com.backend.api.model.ReservationResponse;
import com.backend.api.model.ReturnEquipmentRequest;
import com.backend.entities.AppUser;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentModel;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.HazardClass;
import com.backend.entities.ItemCondition;
import com.backend.entities.Reservation;
import com.backend.entities.ReservationStatus;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.ReservationArchiveRepository;
import com.backend.repositories.ReservationRepository;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    @Mock private ReservationRepository reservationRepository;
    @Mock private ReservationArchiveRepository reservationArchiveRepository;
    @Mock private EquipmentItemRepository equipmentItemRepository;
    @Mock private AppUserRepository userRepository;

    @InjectMocks
    private ReservationService reservationService;

    private AppUser basicUser;
    private AppUser adminUser;
    private EquipmentItem availableItem;

    @BeforeEach
    void setUp() {
        basicUser = new AppUser();
        basicUser.setId(1L);
        basicUser.setFirstName("Anna");
        basicUser.setLastName("Nowak");
        basicUser.setEmail("student@example.com");
        basicUser.setRole(Role.USER);
        basicUser.setClearanceLevel(ClearanceLevel.BASIC);

        adminUser = new AppUser();
        adminUser.setId(3L);
        adminUser.setFirstName("Admin");
        adminUser.setLastName("User");
        adminUser.setEmail("admin@example.com");
        adminUser.setRole(Role.ADMIN);
        adminUser.setClearanceLevel(ClearanceLevel.SPECIALIST);

        EquipmentModel model = new EquipmentModel();
        model.setId(10L);
        model.setName("Dell XPS");

        availableItem = new EquipmentItem();
        availableItem.setId(100L);
        availableItem.setModel(model);
        availableItem.setInventoryNumber("INV-001");
        availableItem.setSerialNumber("SN-001");
        availableItem.setStatus(EquipmentStatus.AVAILABLE);
        availableItem.setCondition(ItemCondition.GOOD);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void auth(AppUser user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user.getEmail(), null, List.of()));
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
    }

    @Test
    void createReservation_validStandard_savesPending() {
        auth(basicUser);
        when(equipmentItemRepository.findById(100L)).thenReturn(Optional.of(availableItem));
        when(reservationRepository.existsOverlapping(eq(100L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> {
            Reservation r = inv.getArgument(0);
            r.setId(50L);
            return r;
        });

        CreateReservationRequest req = new CreateReservationRequest()
                .itemId(100L)
                .startDate(LocalDate.of(2026, 6, 1))
                .endDate(LocalDate.of(2026, 6, 5));

        ReservationResponse res = reservationService.createReservation(req);

        assertThat(res.getId()).isEqualTo(50L);
        assertThat(res.getStatus()).isEqualTo(com.backend.api.model.ReservationStatus.PENDING);
    }

    @Test
    void createReservation_insufficientClearance_throwsConflict() {
        auth(basicUser);
        HazardClass hazard = new HazardClass();
        hazard.setRequiredLevel(ClearanceLevel.SPECIALIST);
        availableItem.getModel().setHazardClass(hazard);

        when(equipmentItemRepository.findById(100L)).thenReturn(Optional.of(availableItem));

        CreateReservationRequest req = new CreateReservationRequest()
                .itemId(100L)
                .startDate(LocalDate.of(2026, 6, 1))
                .endDate(LocalDate.of(2026, 6, 3));

        assertThatThrownBy(() -> reservationService.createReservation(req))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void createReservation_longTermByBasicUser_throwsForbidden() {
        auth(basicUser);
        when(equipmentItemRepository.findById(100L)).thenReturn(Optional.of(availableItem));

        CreateReservationRequest req = new CreateReservationRequest()
                .itemId(100L)
                .startDate(LocalDate.of(2026, 6, 1))
                .endDate(LocalDate.of(2026, 8, 1))
                .longTerm(true)
                .purpose("Grant NCN");

        assertThatThrownBy(() -> reservationService.createReservation(req))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void approveAndIssueAndReturn_fullLifecycle() {
        auth(adminUser);
        Reservation r = new Reservation();
        r.setId(7L);
        r.setUser(basicUser);
        r.setItem(availableItem);
        r.setStatus(ReservationStatus.PENDING);
        r.setStartDate(LocalDate.of(2026, 6, 1));
        r.setEndDate(LocalDate.of(2026, 6, 3));
        r.setCreatedAt(LocalDateTime.now());

        when(reservationRepository.findById(7L)).thenReturn(Optional.of(r));
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(equipmentItemRepository.save(any(EquipmentItem.class))).thenAnswer(inv -> inv.getArgument(0));

        ReservationResponse approved = reservationService.approveReservation(7L);
        assertThat(approved.getStatus()).isEqualTo(com.backend.api.model.ReservationStatus.APPROVED);

        ReservationResponse issued = reservationService.issueEquipment(7L, new IssueEquipmentRequest().issueNote("With charger"));
        assertThat(issued.getStatus()).isEqualTo(com.backend.api.model.ReservationStatus.ISSUED);

        ReservationResponse returned = reservationService.returnEquipment(7L, new ReturnEquipmentRequest()
                .returnNote("Scratch on lid")
                .condition(com.backend.api.model.ItemCondition.WORN)
                .conditionDetails(Map.of("lid", "scratched")));

        assertThat(returned.getStatus()).isEqualTo(com.backend.api.model.ReservationStatus.RETURNED);
        assertThat(availableItem.getCondition()).isEqualTo(ItemCondition.WORN);
        assertThat(availableItem.getConditionDetails()).containsEntry("lid", "scratched");
    }
}
