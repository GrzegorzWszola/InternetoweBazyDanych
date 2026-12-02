package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.backend.api.model.BookedPeriod;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.Reservation;
import com.backend.entities.ReservationStatus;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.ReservationRepository;

@ExtendWith(MockitoExtension.class)
class AvailabilityServiceTest {

    @Mock private EquipmentItemRepository equipmentItemRepository;
    @Mock private ReservationRepository reservationRepository;

    @InjectMocks
    private AvailabilityService availabilityService;

    @Test
    void checkAvailability_handlesAvailableBookedAndInService() {
        EquipmentItem item = new EquipmentItem();
        item.setId(1L);
        item.setStatus(EquipmentStatus.AVAILABLE);

        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 5);

        when(equipmentItemRepository.findById(1L)).thenReturn(Optional.of(item));
        when(reservationRepository.existsOverlapping(eq(1L), eq(from), eq(to), any())).thenReturn(false);
        assertThat(availabilityService.checkAvailability(1L, from, to).getAvailable()).isTrue();

        when(reservationRepository.existsOverlapping(eq(1L), eq(from), eq(to), any())).thenReturn(true);
        assertThat(availabilityService.checkAvailability(1L, from, to).getAvailable()).isFalse();

        item.setStatus(EquipmentStatus.IN_SERVICE);
        assertThat(availabilityService.checkAvailability(1L, from, to).getAvailable()).isFalse();
    }

    @Test
    void listBookedPeriods_mapsActiveReservations() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);

        Reservation r = new Reservation();
        r.setStartDate(LocalDate.of(2026, 5, 10));
        r.setEndDate(LocalDate.of(2026, 5, 12));
        r.setStatus(ReservationStatus.APPROVED);

        when(equipmentItemRepository.existsById(1L)).thenReturn(true);
        when(reservationRepository.findOverlapping(eq(1L), eq(from), eq(to), any())).thenReturn(List.of(r));

        List<BookedPeriod> periods = availabilityService.listBookedPeriods(1L, from, to);

        assertThat(periods).hasSize(1);
        assertThat(periods.get(0).getStatus()).isEqualTo(com.backend.api.model.ReservationStatus.APPROVED);
    }
}
