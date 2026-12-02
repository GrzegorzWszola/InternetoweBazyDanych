package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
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

import com.backend.api.model.EquipmentRequest;
import com.backend.api.model.EquipmentResponse;
import com.backend.entities.AppUser;
import com.backend.entities.Category;
import com.backend.entities.Department;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentModel;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.CategoryRepository;
import com.backend.repositories.DepartmentRepository;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.EquipmentModelRepository;
import com.backend.repositories.HazardClassRepository;
import com.backend.repositories.ReservationArchiveRepository;
import com.backend.repositories.ReservationRepository;

@ExtendWith(MockitoExtension.class)
class EquipmentServiceTest {

    @Mock private EquipmentModelRepository equipmentModelRepository;
    @Mock private EquipmentItemRepository equipmentItemRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private HazardClassRepository hazardClassRepository;
    @Mock private ReservationRepository reservationRepository;
    @Mock private ReservationArchiveRepository reservationArchiveRepository;
    @Mock private AppUserRepository userRepository;

    @InjectMocks
    private EquipmentService equipmentService;

    private AppUser adminUser;
    private AppUser regularUser;

    @BeforeEach
    void setUp() {
        adminUser = new AppUser();
        adminUser.setId(1L);
        adminUser.setEmail("admin@example.com");
        adminUser.setRole(Role.ADMIN);

        regularUser = new AppUser();
        regularUser.setId(2L);
        regularUser.setEmail("user@example.com");
        regularUser.setRole(Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(AppUser user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user.getEmail(), null, List.of()));
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
    }

    @Test
    void createEquipment_asAdmin_createsModelAndItem() {
        authenticateAs(adminUser);

        Category cat = new Category();
        cat.setId(1L);
        cat.setName("Laptops");
        Department dept = new Department();
        dept.setId(2L);
        dept.setName("CS");

        when(equipmentItemRepository.existsByInventoryNumber("INV-001")).thenReturn(false);
        when(equipmentItemRepository.existsBySerialNumber("INV-001")).thenReturn(false);
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(cat));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(dept));
        when(equipmentModelRepository.save(any(EquipmentModel.class))).thenAnswer(inv -> {
            EquipmentModel m = inv.getArgument(0);
            m.setId(10L);
            return m;
        });
        when(equipmentItemRepository.save(any(EquipmentItem.class))).thenAnswer(inv -> {
            EquipmentItem i = inv.getArgument(0);
            i.setId(20L);
            return i;
        });

        EquipmentRequest req = new EquipmentRequest()
                .name("ThinkPad")
                .categoryId(1L)
                .departmentId(2L)
                .inventoryNumber("INV-001");

        EquipmentResponse res = equipmentService.createEquipment(req);

        assertThat(res.getId()).isEqualTo(20L);
        assertThat(res.getModelId()).isEqualTo(10L);
        assertThat(res.getSerialNumber()).isEqualTo("INV-001");
    }

    @Test
    void getEquipment_retiredItem_hiddenFromRegularUserButVisibleToAdmin() {
        EquipmentItem retired = new EquipmentItem();
        retired.setId(5L);
        retired.setStatus(EquipmentStatus.RETIRED);
        retired.setInventoryNumber("INV-RET");
        retired.setSerialNumber("SN-RET");

        when(equipmentItemRepository.findById(5L)).thenReturn(Optional.of(retired));

        authenticateAs(regularUser);
        assertThatThrownBy(() -> equipmentService.getEquipment(5L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        authenticateAs(adminUser);
        assertThat(equipmentService.getEquipment(5L).getId()).isEqualTo(5L);
    }

    @Test
    void deleteEquipment_withReservationHistory_throwsConflict() {
        authenticateAs(adminUser);
        EquipmentItem item = new EquipmentItem();
        item.setId(7L);
        when(equipmentItemRepository.findById(7L)).thenReturn(Optional.of(item));
        when(reservationRepository.existsByItemId(7L)).thenReturn(true);

        assertThatThrownBy(() -> equipmentService.deleteEquipment(7L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        verify(equipmentModelRepository, never()).delete(any(EquipmentModel.class));
    }
}
