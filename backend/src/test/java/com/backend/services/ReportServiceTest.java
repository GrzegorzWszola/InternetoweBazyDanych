package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.backend.api.model.OverdueEntry;
import com.backend.entities.AppUser;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentModel;
import com.backend.entities.Reservation;
import com.backend.entities.ReservationStatus;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.ReservationRepository;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock private ReservationRepository reservationRepository;
    @Mock private AppUserRepository userRepository;

    @InjectMocks
    private ReportService reportService;

    private AppUser admin;
    private AppUser regularUser;

    @BeforeEach
    void setUp() {
        admin = new AppUser();
        admin.setId(1L);
        admin.setEmail("admin@example.com");
        admin.setRole(Role.ADMIN);

        regularUser = new AppUser();
        regularUser.setId(2L);
        regularUser.setFirstName("Jan");
        regularUser.setLastName("Kowalski");
        regularUser.setEmail("user@example.com");
        regularUser.setRole(Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getOverdueReport_asAdmin_sortsLongestOverdueFirst() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin.getEmail(), null, List.of()));
        when(userRepository.findByEmail(admin.getEmail())).thenReturn(Optional.of(admin));

        EquipmentModel model = new EquipmentModel();
        model.setName("Laptop");
        EquipmentItem item = new EquipmentItem();
        item.setId(10L);
        item.setInventoryNumber("INV-1");
        item.setModel(model);

        Reservation r1 = new Reservation();
        r1.setId(1L);
        r1.setUser(regularUser);
        r1.setItem(item);
        r1.setStartDate(LocalDate.of(2026, 6, 1));
        r1.setEndDate(LocalDate.of(2026, 6, 8));
        r1.setStatus(ReservationStatus.ISSUED);
        r1.setIssuedAt(LocalDateTime.of(2026, 6, 1, 9, 0));

        Reservation r2 = new Reservation();
        r2.setId(2L);
        r2.setUser(regularUser);
        r2.setItem(item);
        r2.setStartDate(LocalDate.of(2026, 5, 20));
        r2.setEndDate(LocalDate.of(2026, 6, 3));
        r2.setStatus(ReservationStatus.ISSUED);

        LocalDate asOf = LocalDate.of(2026, 6, 10);
        when(reservationRepository.findOverdue(asOf)).thenReturn(List.of(r1, r2));

        List<OverdueEntry> report = reportService.getOverdueReport(asOf);

        assertThat(report).hasSize(2);
        assertThat(report.get(0).getReservationId()).isEqualTo(2L);
        assertThat(report.get(0).getDaysOverdue()).isEqualTo(7);
        assertThat(report.get(1).getDaysOverdue()).isEqualTo(2);
    }
}
