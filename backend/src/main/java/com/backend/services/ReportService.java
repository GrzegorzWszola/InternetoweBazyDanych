package com.backend.services;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.backend.api.model.OverdueEntry;
import com.backend.entities.AppUser;
import com.backend.entities.Reservation;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.ReservationRepository;

/** Reports for the administrator (F11, use case 5.4). */
@Service
public class ReportService {

    private final ReservationRepository reservationRepository;
    private final AppUserRepository userRepository;

    public ReportService(ReservationRepository reservationRepository, AppUserRepository userRepository) {
        this.reservationRepository = reservationRepository;
        this.userRepository = userRepository;
    }

    /**
     * Overdue returns: status ISSUED and end_date before asOf (default: today).
     * daysOverdue = days between the end date and asOf; longest overdue first.
     */
    @Transactional(readOnly = true)
    public List<OverdueEntry> getOverdueReport(LocalDate asOf) {
        checkAdminRole();
        LocalDate day = asOf != null ? asOf : LocalDate.now();
        return reservationRepository.findOverdue(day).stream()
                .map(r -> mapToEntry(r, day))
                .sorted((a, b) -> Integer.compare(b.getDaysOverdue(), a.getDaysOverdue()))
                .collect(Collectors.toList());
    }

    private OverdueEntry mapToEntry(Reservation r, LocalDate day) {
        OverdueEntry entry = new OverdueEntry()
                .reservationId(r.getId())
                .startDate(r.getStartDate())
                .endDate(r.getEndDate())
                .daysOverdue((int) ChronoUnit.DAYS.between(r.getEndDate(), day))
                .longTerm(r.isLongTerm());
        if (r.getUser() != null) {
            entry.setUserId(r.getUser().getId());
            entry.setUserName(r.getUser().getFirstName() + " " + r.getUser().getLastName());
            entry.setUserEmail(r.getUser().getEmail());
        }
        if (r.getItem() != null) {
            entry.setItemId(r.getItem().getId());
            entry.setInventoryNumber(r.getItem().getInventoryNumber());
            if (r.getItem().getModel() != null) {
                entry.setEquipmentName(r.getItem().getModel().getName());
            }
        }
        if (r.getIssuedAt() != null) {
            entry.setIssuedAt(r.getIssuedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        return entry;
    }

    private void checkAdminRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        AppUser user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
        if (user.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can view reports");
        }
    }
}
